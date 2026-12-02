package app.tabletkiosk.lockdown

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import app.tabletkiosk.Graph
import app.tabletkiosk.log.Level

class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        Graph.log.log(Level.INFO, "lifecycle", "admin_enabled", "Device admin enabled")
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        Graph.log.log(Level.INFO, "lifecycle", "provisioned", "Provisioning complete")
        Graph.lockdown.applyPolicies(Graph.config.current)
    }

    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        Graph.log.log(Level.INFO, "kiosk", "lock_task_on", "Lock task started")
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        Graph.log.log(Level.INFO, "kiosk", "lock_task_off", "Lock task stopped")
    }
}

/**
 * QR provisioning entry points (spec 5.2). The platform requires both activities for a DPC
 * installed during setup; the kiosk always asks for a fully managed device.
 */
class ProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val result = Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE)
        setResult(RESULT_OK, result)
        finish()
    }
}

class PolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Admin extras from the QR code may carry an import address for the initial configuration.
        val extras = intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, android.os.PersistableBundle::class.java)
        extras?.getString("configUrl")?.let { url ->
            getSharedPreferences("provisioning", 0).edit().putString("configUrl", url).putString("configSha256", extras.getString("configSha256")).apply()
        }
        Graph.lockdown.applyPolicies(Graph.config.current)
        setResult(RESULT_OK)
        finish()
    }
}
