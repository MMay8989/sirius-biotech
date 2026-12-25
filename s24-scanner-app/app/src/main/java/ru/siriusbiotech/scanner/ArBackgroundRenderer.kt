package ru.siriusbiotech.scanner

import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * OpenGL ES 3.0 live ARCore camera preview + 3D sparse point cloud overlay renderer.
 * Draws the external OES camera stream with exact display-rotation UV transform and overlays
 * ARCore's live tracked 3D feature points color-coded by confidence.
 */
class ArBackgroundRenderer {
    var cameraTextureId: Int = -1
        private set

    private var bgProgram = 0
    private var bgPosAttrib = 0
    private var bgTexAttrib = 0

    private var pcProgram = 0
    private var pcPosAttrib = 0
    private var pcMvpUniform = 0
    private var pcVbo = 0

    private val quadCoords: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, +1f, -1f, -1f, +1f, +1f, +1f))
            position(0)
        }

    private val quadTexCoords: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)

    fun createOnGlThread() {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        cameraTextureId = textures[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)

        bgProgram = buildProgram(BG_VERTEX_SHADER, BG_FRAGMENT_SHADER)
        bgPosAttrib = GLES30.glGetAttribLocation(bgProgram, "a_Position")
        bgTexAttrib = GLES30.glGetAttribLocation(bgProgram, "a_TexCoord")

        pcProgram = buildProgram(PC_VERTEX_SHADER, PC_FRAGMENT_SHADER)
        pcPosAttrib = GLES30.glGetAttribLocation(pcProgram, "a_Position")
        pcMvpUniform = GLES30.glGetUniformLocation(pcProgram, "u_ModelViewProjection")

        val vbos = IntArray(1)
        GLES30.glGenBuffers(1, vbos, 0)
        pcVbo = vbos[0]
    }

    fun drawCameraBackground(frame: Frame) {
        if (bgProgram == 0 || cameraTextureId < 0) return
        if (frame.hasDisplayGeometryChanged() || quadTexCoords.get(0) == 0f && quadTexCoords.get(1) == 0f) {
            quadCoords.position(0)
            quadTexCoords.position(0)
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                quadCoords,
                Coordinates2d.TEXTURE_NORMALIZED,
                quadTexCoords,
            )
        }
        if (frame.timestamp == 0L) return

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)

        GLES30.glUseProgram(bgProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)

        quadCoords.position(0)
        quadTexCoords.position(0)
        GLES30.glVertexAttribPointer(bgPosAttrib, 2, GLES30.GL_FLOAT, false, 0, quadCoords)
        GLES30.glVertexAttribPointer(bgTexAttrib, 2, GLES30.GL_FLOAT, false, 0, quadTexCoords)
        GLES30.glEnableVertexAttribArray(bgPosAttrib)
        GLES30.glEnableVertexAttribArray(bgTexAttrib)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(bgPosAttrib)
        GLES30.glDisableVertexAttribArray(bgTexAttrib)

        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    fun drawPointCloud(frame: Frame, points: FloatBuffer, numPoints: Int) {
        if (pcProgram == 0 || pcVbo == 0 || numPoints <= 0) return
        val camera = frame.camera
        camera.getViewMatrix(viewMatrix, 0)
        camera.getProjectionMatrix(projMatrix, 0, 0.1f, 80.0f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)

        GLES30.glUseProgram(pcProgram)
        GLES30.glUniformMatrix4fv(pcMvpUniform, 1, false, vpMatrix, 0)

        points.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, pcVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, numPoints * 4 * 4, points, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(pcPosAttrib)
        GLES30.glVertexAttribPointer(pcPosAttrib, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, numPoints)
        GLES30.glDisableVertexAttribArray(pcPosAttrib)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun buildProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val BG_VERTEX_SHADER = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            void main() {
                gl_Position = a_Position;
                v_TexCoord = a_TexCoord;
            }
        """

        private const val BG_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 v_TexCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, v_TexCoord);
            }
        """

        private const val PC_VERTEX_SHADER = """
            uniform mat4 u_ModelViewProjection;
            attribute vec4 a_Position;
            varying float v_Conf;
            void main() {
                v_Conf = clamp(a_Position.w, 0.0, 1.0);
                gl_Position = u_ModelViewProjection * vec4(a_Position.xyz, 1.0);
                gl_PointSize = 6.5;
            }
        """

        private const val PC_FRAGMENT_SHADER = """
            precision mediump float;
            varying float v_Conf;
            void main() {
                vec2 c = gl_PointCoord - vec2(0.5);
                if (dot(c, c) > 0.25) discard;
                vec3 col = mix(vec3(1.0, 0.72, 0.15), vec3(0.0, 0.95, 0.58), v_Conf);
                gl_FragColor = vec4(col, 0.85);
            }
        """
    }
}
