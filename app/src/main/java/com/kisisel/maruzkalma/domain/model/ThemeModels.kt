package com.kisisel.maruzkalma.domain.model

enum class ThemeMode(val labelTr: String) {
    AMOLED("AMOLED Siyah"),
    DARK("Koyu Slate"),
    LIGHT("Açık"),
    SYSTEM("Sistem");

    companion object {
        fun fromStoredName(raw: String?): ThemeMode {
            return entries.firstOrNull { it.name == raw } ?: AMOLED
        }
    }
}

enum class AccentPalette(
    val labelTr: String,
    val previewHex: Long,
    val edgeHex: Long
) {
    EMERALD("Zümrüt", 0xFF2EC27E, 0xFF1F8F5B),
    COBALT("Kobalt", 0xFF3B82F6, 0xFF2359B8),
    INDIGO("İndigo", 0xFF8B5CF6, 0xFF6434C9),
    AMBER("Kehribar", 0xFFF59E0B, 0xFFB87104),
    MONOCHROME("Monokrom", 0xFF8E97A4, 0xFF5D6570);

    companion object {
        fun fromStoredName(raw: String?): AccentPalette {
            return when (raw) {
                "SAGE" -> EMERALD
                "OCEAN" -> COBALT
                "LAVENDER" -> INDIGO
                else -> entries.firstOrNull { it.name == raw } ?: EMERALD
            }
        }
    }
}
