package com.tvcontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Expected keys come from AOSP's keyboard_layout_russian.kcm and the HID Keyboard/Keypad page.
class KeyboardLayoutTest {
    private val shift = MODIFIER_LEFT_SHIFT
    private val ralt = MODIFIER_RIGHT_ALT

    @Test
    fun russianTypesCyrillicPlainAndLatinWithRightAlt() {
        val ru = KeyboardLayout.RUSSIAN
        assertEquals(0x14 to 0, ru.keyFor('й')) // key Q
        assertEquals(0x14 to shift, ru.keyFor('Й'))
        assertEquals(0x14 to ralt, ru.keyFor('q'))
        assertEquals(0x14 to (ralt or shift), ru.keyFor('Q'))
        assertEquals(0x04 to 0, ru.keyFor('ф')) // key A
        assertEquals(0x35 to 0, ru.keyFor('ё')) // key Grave
        assertEquals(0x2F to 0, ru.keyFor('х')) // key [
        assertEquals(0x37 to 0, ru.keyFor('ю')) // key .
    }

    @Test
    fun russianSymbolsUseTheSimplestKey() {
        val ru = KeyboardLayout.RUSSIAN
        assertEquals(0x38 to 0, ru.keyFor('.')) // plain Slash, not Right Alt + Period
        assertEquals(0x38 to shift, ru.keyFor(','))
        assertEquals(0x1F to shift, ru.keyFor('"'))
        assertEquals(0x20 to shift, ru.keyFor('№'))
        assertEquals(0x1F to ralt, ru.keyFor('@'))
        assertEquals(0x24 to shift, ru.keyFor('?'))
        assertEquals(0x31 to ralt, ru.keyFor('|'))
        assertEquals(0x2C to 0, ru.keyFor(' '))
        assertEquals(0x28 to 0, ru.keyFor('\n'))
    }

    @Test
    fun usTypesOnlyUsKeys() {
        assertEquals(0x14 to shift, KeyboardLayout.US.keyFor('Q'))
        assertNull(KeyboardLayout.US.keyFor('й'))
        assertNull(KeyboardLayout.RUSSIAN.keyFor('ß'))
    }
}
