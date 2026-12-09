package com.kostebek.dpi.model

enum class NetworkType(val code: Int, val labelTr: String) {
    UNKNOWN(0, "Bağlantı Yok"),
    WIFI(1, "Wi-Fi"),
    MOBILE(2, "Mobil Veri"),
    ETHERNET(3, "Ethernet");

    companion object {
        fun fromCode(code: Int): NetworkType = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}
