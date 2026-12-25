package com.winlator.cmod.ui.settings

import org.junit.Assert.*
import org.junit.Test

class AddVariableFormTest {
    @Test fun acceptsEmptyValuesAndExtraEquals() {
        assertEquals(EditableEnvVariable("WINEDLLOVERRIDES", "msctf="), readSingleVariable("WINEDLLOVERRIDES=msctf="))
        assertEquals(EditableEnvVariable("WINEDLLOVERRIDES", ""), readSingleVariable("WINEDLLOVERRIDES="))
        assertTrue(isAddableVariableValue(""))
    }
    @Test fun rejectsUnsupportedInputWithoutChangingIt() {
        assertNull(readSingleVariable("A=one two"))
        assertNull(readSingleVariable("A=1\nB=2"))
        assertFalse(isAddableVariableName("BAD NAME", emptySet()))
        assertFalse(isAddableVariableName("WINEESYNC", setOf("WINEESYNC")))
        assertTrue(isAddableVariableName("mesa_glthread", emptySet()))
    }
    @Test fun preservesUnknownFlagsAndReplacesOnlySameKey() {
        assertEquals("fps,unknown,scale=0.7", togglePresetFlag("fps,scale=0.5,unknown", "scale=0.7"))
        assertEquals("unknown", togglePresetFlag("fps,unknown", "fps"))
    }
}
