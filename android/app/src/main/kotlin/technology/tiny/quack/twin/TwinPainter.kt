package technology.tiny.quack.twin

import android.content.res.AssetManager
import android.opengl.GLES30.*
import technology.tiny.quack.kit.DuckMesh
import technology.tiny.quack.kit.DuckSun
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.Vec3
import technology.tiny.quack.kit.linear

/**
 * Draws a [TwinFrame] into whatever is bound. It owns everything on the graphics chip: one mesh, one picture of the
 * studio and one shadow for all views. The numbers are the iPhone app's, so that a duck looks the same on both.
 */
internal class TwinPainter(assets: AssetManager, mesh: DuckMesh) {
    private val duck = TwinShader(assets, "duck.vert", "duck.frag")
    private val shadow = TwinShader(assets, "shadow.vert", "shadow.frag")
    private val floor = TwinShader(assets, "floor.vert", "floor.frag")
    private val ring = TwinShader(assets, "floor.vert", "ring.frag")
    private val onto = TwinShader(assets, "whole.vert", "onto.frag")
    private val near = mesh.near
    private val all = mesh.all
    private val ball = mesh.ball
    private val points = make(::glGenVertexArrays)
    private val nothing = make(::glGenVertexArrays)
    private val shade = make(::glGenTextures)
    private val shadeFrame = make(::glGenFramebuffers)
    private var shaded: Any? = null

    private val camera = FloatArray(16)
    private val sun = FloatArray(16)
    private val ballBones = FloatArray(12).also { it[0] = 0.03f; it[5] = 0.03f; it[10] = 0.03f; it[11] = 0.03f }

    init {
        glBindVertexArray(points)
        glBindBuffer(GL_ARRAY_BUFFER, make(::glGenBuffers))
        glBufferData(GL_ARRAY_BUFFER, mesh.points.limit(), mesh.points, GL_STATIC_DRAW)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, make(::glGenBuffers))
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, mesh.corners.limit(), mesh.corners, GL_STATIC_DRAW)
        for (i in 0..2) glEnableVertexAttribArray(i)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, DuckMesh.STRIDE, 0)
        glVertexAttribPointer(1, 3, GL_BYTE, true, DuckMesh.STRIDE, 12)
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, DuckMesh.STRIDE, 16)
        glBindVertexArray(nothing)
        glDisable(GL_DITHER)
        // The unit each picture stays on.
        glActiveTexture(GL_TEXTURE0); TwinStudio.room(assets)
        glActiveTexture(GL_TEXTURE1); TwinStudio.share(assets)
        glActiveTexture(GL_TEXTURE2)
        glBindTexture(GL_TEXTURE_2D, shade)
        // Sixteen bits over four metres tell a twentieth of a millimetre apart.
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_DEPTH_COMPONENT16, SHADE, SHADE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_COMPARE_REF_TO_TEXTURE)
        TwinStudio.smooth(GL_TEXTURE_2D, GL_LINEAR)
        glBindFramebuffer(GL_FRAMEBUFFER, shadeFrame)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, shade, 0)
        glDrawBuffers(1, intArrayOf(GL_NONE), 0)
        glReadBuffer(GL_NONE)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "No shadows on this chip" }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        // Pictures that come and go use the next one.
        glActiveTexture(GL_TEXTURE3)
    }

    /** Puts a finished picture on the window. */
    fun show(picture: Int, width: Int, height: Int, coded: Boolean) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, width, height)
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
        glBindTexture(GL_TEXTURE_2D, picture)
        onto.use()
        glUniform1i(onto["uPicture"], 3); glUniform1f(onto["uCoded"], if (coded) 1f else 0f)
        glBindVertexArray(nothing)
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    /** `coded` when the target keeps numbers as they are and the shader has to turn light into screen colours. */
    fun draw(f: TwinFrame, target: Int, width: Int, height: Int, coded: Boolean) {
        f.camera.matrix(width.toFloat() / height, camera)
        DuckSun.matrix(f.middle, f.reach, sun)
        f.ball?.let { ballBones[3] = it.x; ballBones[7] = it.y }
        glEnable(GL_DEPTH_TEST); glDepthMask(true); glDisable(GL_BLEND); glEnable(GL_CULL_FACE)
        if (!f.bare) shadows(f)

        glBindFramebuffer(GL_FRAMEBUFFER, target)
        glViewport(0, 0, width, height)
        val back = if (f.dark) DARK else LIGHT
        if (f.bare) glClearColor(0f, 0f, 0f, 0f) else if (coded) glClearColor(back.coded[0], back.coded[1], back.coded[2], 1f) else glClearColor(back.light[0], back.light[1], back.light[2], 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_STENCIL_BUFFER_BIT)
        ducks(f, coded)

        // The floor goes last: what lies behind a duck is then never drawn.
        glBindVertexArray(nothing)
        glDisable(GL_CULL_FACE); glDepthMask(false); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        if (f.bare) glEnable(GL_BLEND)
        floor(f, coded)
        glEnable(GL_BLEND)
        if (f.rings.isNotEmpty()) rings(f, coded)
        glDepthMask(true)
        // Nobody needs the depth again, and copying it out of the chip costs.
        glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, if (target == 0) intArrayOf(GL_DEPTH) else intArrayOf(GL_DEPTH_ATTACHMENT), 0)
    }

    private fun shadows(f: TwinFrame) {
        // A duck that only is looked at from another side keeps its shadow.
        val key = if (f.ducks.size == 1 && f.ball == null) f.ducks[0].bones to f.reach else null
        if (key != null && (shaded as? Pair<*, *>)?.let { it.first === key.first && it.second == key.second } == true) return
        shaded = key
        glBindFramebuffer(GL_FRAMEBUFFER, shadeFrame)
        glViewport(0, 0, SHADE, SHADE)
        glClear(GL_DEPTH_BUFFER_BIT)
        glDisable(GL_CULL_FACE); glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(1.5f, 2f)
        shadow.use()
        glUniformMatrix4fv(shadow["uSunView"], 1, false, sun, 0)
        glBindVertexArray(points)
        for (one in f.ducks) { glUniform4fv(shadow["uBones"], one.bones.size / 4, one.bones, 0); glDrawElements(GL_TRIANGLES, near, GL_UNSIGNED_INT, 0) }
        if (f.ball != null) { glUniform4fv(shadow["uBones"], 3, ballBones, 0); glDrawElements(GL_TRIANGLES, ball, GL_UNSIGNED_INT, all * 4) }
        glDisable(GL_POLYGON_OFFSET_FILL); glEnable(GL_CULL_FACE)
    }

    private fun common(s: TwinShader, f: TwinFrame, coded: Boolean) {
        s.use()
        glUniformMatrix4fv(s["uCamera"], 1, false, camera, 0)
        glUniformMatrix4fv(s["uSunView"], 1, false, sun, 0)
        glUniform1i(s["uShadow"], 2)
        glUniform1f(s["uSoft"], 4.5f / SHADE)
        if (f.bare) glUniform4f(s["uDark"], 0f, 0f, 0f, 0f) else if (f.dark) glUniform4f(s["uDark"], 0f, 0f, 0f, 0.6f) else glUniform4f(s["uDark"], SHADOW[0], SHADOW[1], SHADOW[2], 0.17f)
        glUniform1f(s["uCoded"], if (coded) 1f else 0f)
    }
    private fun way(at: Int, v: Vec3) = glUniform3f(at, v.x, v.y, v.z)
    private fun light(at: Int, c: FloatArray, strength: Float) = glUniform3f(at, c[0] * strength, c[1] * strength, c[2] * strength)

    private fun ducks(f: TwinFrame, coded: Boolean) {
        val s = duck
        common(s, f, coded)
        glUniform1i(s["uStudio"], 0); glUniform1i(s["uShare"], 1)
        way(s["uEye"], f.camera.eye); way(s["uSun"], DuckSun.sun); way(s["uRim"], DuckSun.rim)
        light(s["uSunLight"], SUN, if (f.dark) 0.8f else 0.9f)
        light(s["uRimLight"], RIM, if (f.dark) 1.1f else 0.5f)
        glUniform1f(s["uGlow"], if (f.dark) 0.9f else 1.38f)
        glBindVertexArray(points)
        for (one in f.ducks) {
            glUniform4fv(s["uBones"], one.bones.size / 4, one.bones, 0)
            glUniform3fv(s["uTint"], 4, if (one.away) AWAY else SHELLS.getValue(one.color), 0)
            glUniform1f(s["uFade"], if (one.away) 0.486f else 1f)
            glDrawElements(GL_TRIANGLES, if (one.simple) near else all, GL_UNSIGNED_INT, 0)
        }
        if (f.ball != null) {
            glUniform4fv(s["uBones"], 3, ballBones, 0)
            glUniform3fv(s["uTint"], 4, BALL, 0)
            glUniform1f(s["uFade"], 1f)
            glDrawElements(GL_TRIANGLES, ball, GL_UNSIGNED_INT, all * 4)
        }
    }
    private fun floor(f: TwinFrame, coded: Boolean) {
        val s = floor
        common(s, f, coded)
        val wide = if (f.group) 3f else 1f
        glUniform4f(s["uSpot"], 0f, 0f, 0f, if (f.bare) 0.145f else if (f.group) 3f else 1.5f)
        val back = (if (f.dark) DARK else LIGHT).light
        if (f.bare) glUniform4f(s["uBack"], 0f, 0f, 0f, 0f) else glUniform4f(s["uBack"], back[0], back[1], back[2], 1f)
        glUniform2f(s["uSlide"], f.slide.x, f.slide.y)
        glUniform4f(s["uLayers"], if (f.dark && !f.bare) 0.075f else 0f, if (f.bare) 0f else if (f.dark) 0.34f else 0.55f, if (f.group) 0f else f.contact, 0.75f * wide)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun rings(f: TwinFrame, coded: Boolean) {
        val s = ring.use()
        glUniformMatrix4fv(s["uCamera"], 1, false, camera, 0)
        glUniform1f(s["uCoded"], if (coded) 1f else 0f)
        for (one in f.rings) {
            val ink = linear(one.hue)
            glUniform4f(s["uSpot"], one.at.x, one.at.y, 0.001f, one.outer + 0.004f)
            glUniform2f(s["uRadii"], one.inner, one.outer)
            glUniform4f(s["uInk"], ink[0], ink[1], ink[2], one.strength)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    private class Back(hex: Int) { val light = linear(hex); val coded = FloatArray(3) { (hex shr (16 - it * 8) and 255) / 255f } }
    companion object {
        private const val SHADE = 1024
        private val LIGHT = Back(0xF3F6F3)
        private val DARK = Back(0x111714)
        private val SHADOW = linear(0x102916)
        private val SUN = linear(0xFFF8E6)
        private val RIM = linear(0xE2EFFF)
        private val white = floatArrayOf(1f, 1f, 1f)
        /** The shell's plastic, then what tints everything painted, metal and glass. */
        private val SHELLS = Shell.entries.associateWith { linear(hue(it)) + white + white + white }
        private val AWAY = linear(0xB9BFBA) + linear(0x9AA39D) + white + white
        private val BALL = linear(TwinFrame.BALL).let { it + it + it + it }
        private fun hue(shell: Shell): Int = when (shell) { Shell.cream -> 0xFFEFD0; Shell.sky -> 0x86C9EE; Shell.lavender -> 0xC1B0EE; Shell.graphite -> 0x44454A }

        fun make(create: (Int, IntArray, Int) -> Unit): Int = IntArray(1).also { create(1, it, 0) }[0]
    }
}
