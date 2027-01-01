package com.hereliesaz.illumera.crash

import com.hereliesaz.illumera.data.remote.StremioAuthError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignedOutTest {
    @Test fun `an ended session is not filed, other failures are`() {
        assertTrue(isSignedOut(RuntimeException(StremioAuthError.InvalidCredentials("Session does not exist"))))
        assertFalse(isSignedOut(StremioAuthError.UnknownError("boom")))
        assertFalse(isSignedOut(null))
    }
}
