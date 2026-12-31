package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DiagramsTest {
    @Test
    fun `only code that describes a picture is drawn`() {
        assertThat(listOf("mermaid", "Mermaid", "mmd", "svg", "kotlin", "", "math", "html").map(::diagramKind)).containsExactly("mermaid", "mermaid", "mermaid", "svg", null, null, null, null).inOrder()
    }

    @Test
    fun `a wide diagram is made smaller only as far as it can be read`() {
        assertThat(diagramScale(200f, 300f)).isEqualTo(1f)
        assertThat(diagramScale(400f, 300f)).isEqualTo(0.75f)
        assertThat(diagramScale(3_000f, 300f)).isEqualTo(0.62f)
    }
}
