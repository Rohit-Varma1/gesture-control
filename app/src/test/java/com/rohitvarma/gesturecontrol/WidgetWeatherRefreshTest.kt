package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetWeatherRefreshTest {
    private class Node(
        override val label: String? = null,
        override val clickable: Boolean = false,
        override val widthDp: Float = 48f,
        override val heightDp: Float = 48f,
        override val children: List<WidgetNode> = emptyList(),
    ) : WidgetNode

    private val labels = setOf("Refresh weather data", "Actualiser")

    private fun widget(vararg children: WidgetNode) =
        Node(clickable = true, widthDp = 347f, heightDp = 559f, children = children.toList())

    @Test
    fun `the labelled button itself is pressed`() {
        val button = Node(label = "Refresh weather data", clickable = true)
        assertSame(button, findWidgetRefreshButton(widget(Node(clickable = true), Node(children = listOf(button))), labels))
    }

    @Test
    fun `the phone's language counts`() {
        val button = Node(label = "Actualiser", clickable = true)
        assertSame(button, findWidgetRefreshButton(widget(button), labels))
    }

    @Test
    fun `a labelled picture is pressed through the small button around it`() {
        val button = Node(clickable = true, children = listOf(Node(label = "Refresh weather data", widthDp = 20f, heightDp = 20f)))
        assertSame(button, findWidgetRefreshButton(widget(button), labels))
    }

    @Test
    fun `a labelled box is pressed through the button it holds`() {
        val button = Node(clickable = true, widthDp = 24f, heightDp = 24f)
        assertSame(button, findWidgetRefreshButton(widget(Node(label = "Refresh weather data", children = listOf(button))), labels))
    }

    @Test
    fun `never the widget itself, which opens the app`() {
        assertNull(findWidgetRefreshButton(widget(Node(label = "Refresh weather data")), labels))
    }

    @Test
    fun `never a card, even a labelled one`() {
        assertNull(findWidgetRefreshButton(widget(Node(label = "Refresh weather data", clickable = true, widthDp = 300f)), labels))
    }

    @Test
    fun `never a button past a big clickable card around the label`() {
        val card = Node(clickable = true, widthDp = 300f, heightDp = 90f, children = listOf(Node(label = "Refresh weather data")))
        assertNull(findWidgetRefreshButton(widget(card), labels))
    }

    @Test
    fun `no label, nothing pressed`() {
        assertNull(findWidgetRefreshButton(widget(Node(clickable = true), Node(label = "Cloudy", clickable = true)), labels))
    }

    @Test
    fun `a spinner never replaces a forecast, a forecast always replaces a forecast or a spinner`() {
        assertFalse(keepsWidgetReadable(now = 28, next = 0))
        assertFalse(keepsWidgetReadable(now = 28, next = 1))
        assertTrue(keepsWidgetReadable(now = 28, next = 28))
        assertTrue(keepsWidgetReadable(now = 28, next = 20))
        assertTrue(keepsWidgetReadable(now = 0, next = 1))
        assertFalse(keepsWidgetReadable(now = 0, next = 0))
    }
}
