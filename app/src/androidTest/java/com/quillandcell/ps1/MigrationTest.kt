package com.quillandcell.ps1

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.ps1.data.db.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** v1 (Phase 1, already on test phones) -> v2 keeps data and adds the new columns. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java,
        emptyList(), FrameworkSQLiteOpenHelperFactory(),
    )

    @Test fun migrate1To2() {
        helper.createDatabase("mig.db", 1).apply {
            execSQL("INSERT INTO library_folders (id, tree_uri, display_name, added_at) VALUES (1, 't', 'PSX', 0)")
            execSQL("INSERT INTO games (id, folder_id, group_key, title, disc_count, play_time_sec, favorite, added_at) VALUES (1, 1, 'ff7', 'FF7', 1, 42, 1, 0)")
            execSQL("INSERT INTO discs (game_id, disc_number, document_uri, file_name, format, size_bytes, last_modified) VALUES (1, 1, 'u', 'FF7.chd', 'CHD', 1, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate("mig.db", 2, true)
        db.query("SELECT relative_path FROM discs").use { c -> c.moveToFirst(); assertEquals("", c.getString(0)) }
        db.query("SELECT play_time_sec, playlist_path FROM games").use { c ->
            c.moveToFirst(); assertEquals(42, c.getInt(0)); assertEquals(true, c.isNull(1))
        }
    }

    @Test fun migrate2To3AddsCheatsAndMultitap() {
        helper.createDatabase("mig3.db", 2).apply {
            execSQL("INSERT INTO library_folders (id, tree_uri, display_name, added_at) VALUES (1, 't', 'PSX', 0)")
            execSQL("INSERT INTO games (id, folder_id, group_key, title, disc_count, play_time_sec, favorite, added_at) VALUES (1, 1, 'ff7', 'FF7', 1, 42, 1, 0)")
            execSQL("INSERT INTO game_settings (game_id, shader) VALUES (1, 'CRT')")
            close()
        }
        val db = helper.runMigrationsAndValidate("mig3.db", 3, true)
        db.query("SELECT shader, multitap FROM game_settings").use { c ->
            c.moveToFirst(); assertEquals("CRT", c.getString(0)); assertEquals(true, c.isNull(1))
        }
        db.execSQL("INSERT INTO cheats (group_key, description, code, enabled, sort_order) VALUES ('ff7', 'Max gil', '8009D260 FFFF', 1, 0)")
        db.query("SELECT COUNT(*) FROM cheats").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }

    @Test fun migrate3To4AddsCpuBoostAndTurboCd() {
        helper.createDatabase("mig4.db", 3).apply {
            execSQL("INSERT INTO library_folders (id, tree_uri, display_name, added_at) VALUES (1, 't', 'PSX', 0)")
            execSQL("INSERT INTO games (id, folder_id, group_key, title, disc_count, play_time_sec, favorite, added_at) VALUES (1, 1, 'ff7', 'FF7', 1, 42, 1, 0)")
            execSQL("INSERT INTO game_settings (game_id, multitap) VALUES (1, 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate("mig4.db", 4, true)
        db.query("SELECT multitap, cpu_boost, turbo_cd FROM game_settings").use { c ->
            c.moveToFirst(); assertEquals(1, c.getInt(0)); assertEquals(true, c.isNull(1)); assertEquals(true, c.isNull(2))
        }
    }
}
