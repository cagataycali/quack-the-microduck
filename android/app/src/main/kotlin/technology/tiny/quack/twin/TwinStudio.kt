package technology.tiny.quack.twin

import android.content.res.AssetManager
import android.opengl.GLES30.*
import technology.tiny.quack.twin.TwinPainter.Companion.make

/** The pictures the duck's surfaces mirror. The chip draws them once, in a few milliseconds, so no file has to hold them. */
internal object TwinStudio {
    /** Every finish by its roughness, in the order of `DuckModel.Finish`. */
    private val ROUGH = floatArrayOf(0.40f, 0.46f, 0.30f, 0.08f)

    /** The sides of a cube map, each as what its picture's right, bottom and middle point to. */
    private val SIDES = arrayOf(
        floatArrayOf(0f, 0f, -1f, 0f, -1f, 0f, 1f, 0f, 0f), floatArrayOf(0f, 0f, 1f, 0f, -1f, 0f, -1f, 0f, 0f),
        floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f), floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, -1f, 0f),
        floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f), floatArrayOf(-1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f),
    )

    /** The room around the duck: one level for glass, metal, shell and paint, the rougher the smaller, and one for its soft light. */
    fun room(assets: AssetManager): Int {
        val room = make(::glGenTextures)
        glBindTexture(GL_TEXTURE_CUBE_MAP, room)
        glTexStorage2D(GL_TEXTURE_CUBE_MAP, 5, GL_RGB10_A2, 128, 128)
        smooth(GL_TEXTURE_CUBE_MAP, GL_LINEAR_MIPMAP_NEAREST)
        val s = TwinShader(assets, "whole.vert", "studio.frag").use()
        draw {
            listOf(ROUGH[3] to 64, ROUGH[2] to 256, ROUGH[0] to 256, ROUGH[1] to 256, -1f to 512).forEachIndexed { level, (rough, tries) ->
                glViewport(0, 0, 128 shr level, 128 shr level)
                glUniform1f(s["uRough"], rough); glUniform1i(s["uTries"], tries)
                SIDES.forEachIndexed { i, side ->
                    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, room, level)
                    glUniformMatrix3fv(s["uSide"], 1, false, side, 0)
                    glDrawArrays(GL_TRIANGLES, 0, 3)
                }
            }
        }
        return room
    }
    /** How much of the room each finish mirrors: a row for each, from its edge to straight at it. */
    fun share(assets: AssetManager): Int {
        val share = make(::glGenTextures)
        glBindTexture(GL_TEXTURE_2D, share)
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGB10_A2, 64, 4)
        smooth(GL_TEXTURE_2D, GL_LINEAR)
        val s = TwinShader(assets, "whole.vert", "share.frag").use()
        draw {
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, share, 0)
            glUniform1f(s["uWide"], 64f)
            ROUGH.forEachIndexed { row, rough -> glViewport(0, row, 64, 1); glUniform1f(s["uRough"], rough); glDrawArrays(GL_TRIANGLES, 0, 3) }
        }
        return share
    }
    fun smooth(kind: Int, small: Int) {
        glTexParameteri(kind, GL_TEXTURE_MIN_FILTER, small)
        glTexParameteri(kind, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(kind, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(kind, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    }
    private fun draw(all: () -> Unit) {
        val frame = make(::glGenFramebuffers)
        glBindFramebuffer(GL_FRAMEBUFFER, frame)
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
        all()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(1, intArrayOf(frame), 0)
    }
}
