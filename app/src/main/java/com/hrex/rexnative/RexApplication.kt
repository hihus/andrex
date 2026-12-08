package com.hrex.rexnative

import android.app.Application
import net.schmizz.sshj.common.SecurityUtils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class RexApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            // Android ships a stripped provider named "BC". SSHj asks for
            // X25519 through the provider named "BC"; replace the platform
            // provider with the full BouncyCastle build so curve25519 works.
            Security.removeProvider(SecurityUtils.BOUNCY_CASTLE)
            Security.addProvider(BouncyCastleProvider())
            SecurityUtils.setSecurityProvider(SecurityUtils.BOUNCY_CASTLE)
        }
    }
}
