package dev.smartdialer.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SchemeTest {
    @Test
    fun everySettingHasAGeneratedScheme() {
        for (style in ColorStyle.entries) {
            for (seed in SeedColor.entries) {
                for (second in SeedColor.entries) {
                    for (dark in listOf(false, true)) {
                        val key = schemeKey(style, seed, second, dark)
                        assertNotNull(key, GeneratedColors.schemes[key])
                        assertEquals(key, GeneratedColors.roles.size * 6, GeneratedColors.schemes[key]!!.length)
                    }
                }
            }
        }
    }

    @Test
    fun everyRoleUsedByTheThemeExists() {
        for (key in GeneratedColors.schemes.keys) {
            generatedScheme(key, key.endsWith("-dark"))
            callColors(key)
        }
    }
}
