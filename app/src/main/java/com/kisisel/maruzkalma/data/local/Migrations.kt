package com.kisisel.maruzkalma.data.local

import androidx.room.migration.Migration

/**
 * Gelecek şema sürümleri için migration kayıt noktası.
 * Veri kaybını önlemek amacıyla fallbackToDestructiveMigration() kesinlikle kullanılmaz.
 *
 * Örnek:
 * val MIGRATION_1_2 = object : Migration(1, 2) {
 *     override fun migrate(db: SupportSQLiteDatabase) {
 *         db.execSQL("ALTER TABLE tasks ADD COLUMN note TEXT")
 *     }
 * }
 */
object Migrations {
    val ALL: Array<Migration> = arrayOf(
        // Gelecek sürümlerde MIGRATION_1_2, MIGRATION_2_3 vb. buraya eklenecek.
    )
}
