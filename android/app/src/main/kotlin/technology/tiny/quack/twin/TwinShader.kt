package technology.tiny.quack.twin

import android.content.res.AssetManager
import android.opengl.GLES30.*

/** One of the shaders in `assets/twin`, ready to use. */
internal class TwinShader(assets: AssetManager, vertex: String, fragment: String) {
    private val program = glCreateProgram()
    private val places = HashMap<String, Int>()

    init {
        val parts = listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment).map { (kind, name) ->
            glCreateShader(kind).also {
                glShaderSource(it, text(assets, name)); glCompileShader(it)
                glAttachShader(program, it)
            }
        }
        glLinkProgram(program)
        val done = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, done, 0)
        val why = if (done[0] == 0) parts.joinToString(" ") { glGetShaderInfoLog(it) } + glGetProgramInfoLog(program) else ""
        parts.forEach(::glDeleteShader)
        check(done[0] != 0) { "$fragment: $why" }
    }
    fun use(): TwinShader { glUseProgram(program); return this }
    operator fun get(name: String): Int = places.getOrPut(name) { glGetUniformLocation(program, name) }

    companion object {
        /** `#include shade` puts the file shade.glsl in its place. */
        private fun text(assets: AssetManager, name: String): String =
            assets.open("twin/$name").bufferedReader().use { it.readText() }.replace(Regex("#include (\\w+)")) { text(assets, it.groupValues[1] + ".glsl") }
    }
}
