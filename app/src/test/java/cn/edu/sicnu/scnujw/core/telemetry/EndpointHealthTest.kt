package cn.edu.sicnu.scnujw.core.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 端点偏好只接受 https base；非法值不能写进 prefs，也不能影响回退顺序。 */
class EndpointHealthTest {

    @Test
    fun `base 规范化`() {
        assertEquals("https://a:8443", EndpointHealth.normalize(" https://a:8443/ "))
        assertEquals("https://a", EndpointHealth.normalize("https://a"))
        assertNull(EndpointHealth.normalize("http://a"))
        assertNull(EndpointHealth.normalize("https://"))
        assertNull(EndpointHealth.normalize(""))
        assertNull(EndpointHealth.normalize(null))
    }
}
