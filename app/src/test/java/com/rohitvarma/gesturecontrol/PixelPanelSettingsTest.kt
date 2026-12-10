package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class PixelPanelSettingsTest {
    private val fixture = """{"_applied_timestamp":1788376541988,"android.theme.customization.system_palette":"333333","android.theme.customization.accent_color":"333333","android.theme.customization.color_source":"preset","android.theme.customization.color_index":"1","android.theme.customization.theme_style":"MONOCHROMATIC"}"""
    @Test fun preservesOriginalAcrossWrites() {
        val first = mergePanelPalette(fixture,0x7C4DFF,PanelPaletteStyle.TONAL_SPOT)!!
        assertEquals(fixture,restorePanelPalette(first.json,first.remembered))
        val second = mergePanelPalette(first.json,0x00BFA5,PanelPaletteStyle.VIBRANT,first.remembered)!!
        assertTrue(second.json.contains("\"00BFA5\""))
        assertEquals(fixture,restorePanelPalette(second.json,second.remembered))
        val changed = second.json.replace("VIBRANT","SPRITZ")
        assertEquals(fixture.replace("MONOCHROMATIC","SPRITZ"),restorePanelPalette(changed,second.remembered))
    }
    @Test fun malformedAndMissingFields() {
        for (bad in listOf(null,"","null","garbage","{\"a\":1,}"))
            assertNull(mergePanelPalette(bad,0,PanelPaletteStyle.SPRITZ))
        val write = mergePanelPalette("{}",0,PanelPaletteStyle.SPRITZ)!!
        assertEquals("{}",restorePanelPalette(write.json,write.remembered))
        assertNull(restorePanelPalette(write.json,null))
        assertNull(restorePanelPalette("{}",write.remembered))
    }
    @Test fun colours() {
        for (h in listOf(0,120,240,300)) assertTrue(kotlin.math.abs(PixelPanelSettings.hueOf(PixelPanelSettings.colourForHue(h))-h)<=1)
        assertEquals(0x00BFA5,PixelPanelSettings.PRESETS[0].colour)
        assertTrue(mergePanelPalette("{}",0x00BFA5,PanelPaletteStyle.VIBRANT)!!.json.contains("\"00BFA5\""))
    }
}
