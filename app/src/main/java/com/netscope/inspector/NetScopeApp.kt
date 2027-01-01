package com.netscope.inspector

import android.app.Application
import com.netscope.inspector.data.TrafficRepository
import com.netscope.inspector.tls.CertAuthorityManager

class NetScopeApp : Application() {
    lateinit var repository: TrafficRepository
        private set
    lateinit var certAuthority: CertAuthorityManager
        private set

    override fun onCreate() {
        super.onCreate()
        repository = TrafficRepository(this)
        certAuthority = CertAuthorityManager(this)
    }
}
