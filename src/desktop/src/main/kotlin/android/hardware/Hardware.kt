package android.hardware

/**
 * `android.hardware.*`. Virtual displays, input devices and hardware buffers are
 * Android-specific plumbing: upstream uses them only to capture the agent's own
 * screen, which on Windows goes through the desktop capture path instead
 * (`com.openminis.desktop`), so these are inert but shape-compatible.
 */
class HardwareBuffer private constructor(
    private val width: Int,
    private val height: Int,
) : AutoCloseable {

    fun getWidth(): Int = width
    fun getHeight(): Int = height
    fun getFormat(): Int = 1
    fun getUsage(): Long = 0L
    fun isClosed(): Boolean = false
    override fun close() {}

    companion object {
        const val USAGE_CPU_READ_OFTEN = 0x00000003L
        const val USAGE_CPU_WRITE_OFTEN = 0x00000030L
        const val USAGE_GPU_SAMPLED_IMAGE = 0x00000100L
        const val BDS_32BPP = 0x00000000
        const val BDS_24BPP = 0x00000001

        @JvmStatic
        fun create(width: Int, height: Int, format: Int, usage: Long): HardwareBuffer =
            HardwareBuffer(width, height)
    }
}
