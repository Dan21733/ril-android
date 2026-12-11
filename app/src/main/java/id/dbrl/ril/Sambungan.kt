package id.dbrl.ril

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Tes sambungan (11 Des 2026): memeriksa jalur Ril ke server toko dan printer, tahap demi tahap,
 * lalu menyimpulkan di mana putusnya dalam bahasa biasa.
 *
 * Pemicunya: satu tablet Ril-nya "offline" padahal Tailscale online dan Chrome di tablet yang sama
 * bisa membuka server. Pengecekan dijalankan dari proses Ril sendiri, jadi aturan jaringan per
 * aplikasi (Tailscale split tunneling, izin data Samsung) ikut teruji — sama dengan yang dialami
 * halaman kasir di WebView.
 *
 * Panggil dari thread latar: DNS, soket, dan HTTPS bisa menunggu beberapa detik.
 */
object Sambungan {
    private const val BATAS_DNS_MS = 5000L
    private const val BATAS_SAMBUNG_MS = 5000
    private const val BATAS_BACA_MS = 8000

    data class Hasil(val kesimpulan: String, val rincian: String, val baik: Boolean)

    private data class Tahap(val ok: Boolean, val teks: String)

    fun uji(c: Context, alamat: String, kasir: Boolean, printer: String): Hasil {
        val rincian = StringBuilder()
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        // 1. Jaringan tablet dan jaringan yang dipakai Ril sendiri.
        @Suppress("DEPRECATION")
        val semua = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
        val adaVpn = semua.any { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        val adaWifi = semua.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
        val milikRil = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val rilLewatVpn = milikRil?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        rincian.appendLine("Jaringan tablet: ${jenisSemua(semua)}")
        rincian.appendLine("Jaringan yang dipakai Ril: ${milikRil?.let { jenis(it) } ?: "TIDAK ADA"}")

        // 2–4. Server: nama → sambungan → jawaban.
        val u = Uri.parse(alamat)
        val host = u.host.orEmpty()
        val port = if (u.port > 0) u.port else 443
        rincian.appendLine("Server: $host:$port")

        val dns = cariNama(host)
        rincian.appendLine("1. Cari nama server: ${dns.teks}")
        val tcp = if (dns.ok) sambung(host, port) else Tahap(false, "dilewati")
        rincian.appendLine("2. Sambung ke server: ${tcp.teks}")
        val periksa = if (kasir) "${u.scheme}://${u.authority}/api/health/" else alamat
        val http = if (tcp.ok) minta(periksa) else Tahap(false, "dilewati")
        rincian.appendLine("3. Jawaban server: ${http.teks}")

        // 5. Printer lewat Wi-Fi toko (tidak lewat Tailscale).
        val cetak = if (printer.isEmpty()) null else {
            val (ph, pp) = Printer.pisah(printer)
            val wifi = Printer.wifi(c)
            val mulai = SystemClock.elapsedRealtime()
            val ok = Printer.terbuka(wifi, ph, pp, BATAS_SAMBUNG_MS)
            val teks = when {
                wifi == null -> "tidak ada Wi-Fi"
                ok -> "menjawab (${SystemClock.elapsedRealtime() - mulai} ms)"
                else -> "TIDAK menjawab"
            }
            Tahap(ok, teks)
        }
        rincian.appendLine("Printer ${printer.ifEmpty { "belum diatur" }}: ${cetak?.teks ?: "-"}")

        val kesimpulan = when {
            semua.isEmpty() ->
                "Tablet tidak tersambung ke jaringan apa pun. Nyalakan Wi-Fi atau data seluler."
            http.ok && cetak?.ok == false ->
                "Server baik. Printer tidak menjawab: cek printer menyala, kertas, dan kabel LAN; lalu Cari printer di menu printer."
            http.ok ->
                "Sambungan ke server baik. Kalau halaman masih offline, pilih Muat ulang halaman."
            !adaVpn ->
                "Tailscale tidak tersambung di tablet ini. Buka Tailscale lalu sambungkan, kemudian tes lagi."
            !rilLewatVpn ->
                "Tailscale tersambung, tetapi Ril TIDAK lewat Tailscale. Buka Tailscale → Settings, pastikan Ril tidak dikecualikan (split tunneling / excluded apps). Cek juga izin data Ril di Pengaturan Android."
            !dns.ok ->
                "Nama server tidak ditemukan lewat Tailscale. Buka Tailscale dan pastikan tersambung (MagicDNS), lalu tes lagi."
            !tcp.ok && cetak?.ok == false && adaWifi ->
                "Ril tidak bisa menghubungi server maupun printer. Kemungkinan jaringan untuk Ril diblokir: cek Pengaturan → Aplikasi → Ril → data (izinkan Wi-Fi & data, Penghemat data)."
            !tcp.ok ->
                "Server tidak bisa dihubungi. Cek komputer server menyala dan online di Tailscale."
            else ->
                "Server tersambung tetapi jawabannya bermasalah (lihat tahap 3). Foto layar ini dan kirim ke pemilik."
        }
        return Hasil(kesimpulan, rincian.toString().trimEnd(), http.ok && cetak?.ok != false)
    }

    private fun jenis(c: NetworkCapabilities): String {
        val nama = when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN/Tailscale"
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
            c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "LAN"
            else -> "lain"
        }
        return nama + if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) " (internet OK)" else " (tanpa internet)"
    }

    private fun jenisSemua(semua: List<NetworkCapabilities>) = semua.joinToString(", ") { jenis(it) }.ifEmpty { "TIDAK ADA" }

    private fun sebab(e: Throwable): String {
        val akar = generateSequence(e) { it.cause }.last()
        return "${akar.javaClass.simpleName}: ${akar.message ?: "-"}".take(160)
    }

    /** DNS bisa menggantung lama kalau resolver VPN tidak menjawab, jadi dibatasi waktu. */
    private fun cariNama(host: String): Tahap {
        if (host.isEmpty()) return Tahap(false, "alamat server kosong")
        val pelaksana = Executors.newSingleThreadExecutor()
        return try {
            val mulai = SystemClock.elapsedRealtime()
            val ip: Array<InetAddress> = pelaksana.submit(Callable { InetAddress.getAllByName(host) })
                .get(BATAS_DNS_MS, TimeUnit.MILLISECONDS)
            val daftar = ip.joinToString(", ") { it.hostAddress.orEmpty() }
            val tailscale = ip.any { it is Inet4Address && tailscaleIp(it) }
            Tahap(true, "$daftar${if (tailscale) " (Tailscale)" else ""} · ${SystemClock.elapsedRealtime() - mulai} ms")
        } catch (e: java.util.concurrent.TimeoutException) {
            Tahap(false, "GAGAL: tidak ada jawaban dalam ${BATAS_DNS_MS / 1000} detik")
        } catch (e: Exception) {
            Tahap(false, "GAGAL: ${sebab(e)}")
        } finally {
            pelaksana.shutdownNow()
        }
    }

    /** 100.64.0.0/10: alamat Tailscale. */
    private fun tailscaleIp(a: Inet4Address): Boolean {
        val b = a.address
        val pertama = b[0].toInt() and 0xff
        val kedua = b[1].toInt() and 0xff
        return pertama == 100 && kedua in 64..127
    }

    private fun sambung(host: String, port: Int): Tahap = try {
        val mulai = SystemClock.elapsedRealtime()
        Socket().use { it.connect(InetSocketAddress(host, port), BATAS_SAMBUNG_MS) }
        Tahap(true, "berhasil (${SystemClock.elapsedRealtime() - mulai} ms)")
    } catch (e: Exception) {
        Tahap(false, "GAGAL: ${sebab(e)}")
    }

    private fun minta(alamat: String): Tahap {
        var k: HttpURLConnection? = null
        return try {
            val mulai = SystemClock.elapsedRealtime()
            val kon = (URL(alamat).openConnection() as HttpURLConnection).apply {
                connectTimeout = BATAS_SAMBUNG_MS
                readTimeout = BATAS_BACA_MS
                instanceFollowRedirects = false
                useCaches = false
            }
            k = kon
            val kode = kon.responseCode
            val ms = SystemClock.elapsedRealtime() - mulai
            // 2xx = sehat; 3xx (gudang mengarahkan ke halaman masuk) juga tanda server hidup.
            if (kode in 200..399) Tahap(true, "HTTP $kode ($ms ms)") else Tahap(false, "HTTP $kode ($ms ms)")
        } catch (e: Exception) {
            Tahap(false, "GAGAL: ${sebab(e)}")
        } finally {
            k?.disconnect()
        }
    }
}
