package com.kisisel.maruzkalma.domain.model

enum class ThemeMode(val labelTr: String) {
    SYSTEM("Sistem"),
    DARK("Koyu"),
    AMOLED("AMOLED Siyah"),
    LIGHT("Açık")
}

enum class AccentPalette(
    val labelTr: String,
    val previewHex: Long
) {
    SAGE("Adaçayı", 0xFF426658),
    OCEAN("Okyanus", 0xFF3A647A),
    LAVENDER("Lavanta", 0xFF6B5B8A),
    AMBER("Kehribar", 0xFF8C6A3E),
    MONOCHROME("Monokrom", 0xFF6B706E)
}
