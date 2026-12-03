package com.gaiaframework.gaia

import android.security.NetworkSecurityPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeAcceptanceNetworkPolicyTest {
    @Test
    fun disposableLoopbackIsPermittedWithoutAllowingRemoteCleartext() {
        val policy = NetworkSecurityPolicy.getInstance()

        assertTrue(policy.isCleartextTrafficPermitted("127.0.0.1"))
        assertFalse(policy.isCleartextTrafficPermitted("example.com"))
        assertFalse(policy.isCleartextTrafficPermitted("192.0.2.1"))
        assertFalse(policy.isCleartextTrafficPermitted())
    }
}
