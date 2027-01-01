package app.vee

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.provider.Settings

/**
 * أدوات الشبكة والموقع — الموجة 4.
 * واي فاي + بلوتوث + الموقع الحالي.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private fun Context.wifi(): WifiManager? =
    applicationContext.getSystemService(WifiManager::class.java)

private fun Context.btAdapter(): BluetoothAdapter? =
    (getSystemService(BluetoothManager::class.java) ?: return null).adapter

private fun Context.hasPerm(name: String): Boolean =
    checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

private fun Context.wifiStatus(): Reply {
    val w = wifi() ?: return fail(tr("مفيش واي فاي على الجهاز", "No Wi-Fi on this device"))
    return try {
        val on = w.isWifiEnabled
        val ssid = w.connectionInfo?.ssid?.trim('"').orEmpty()
        val label = when {
            !on -> tr("الواي فاي مقفول", "Wi-Fi is off")
            ssid.isEmpty() || ssid == "<unknown ssid>" -> tr("الواي فاي شغال بس مش متصل", "Wi-Fi on but not connected")
            else -> tr("متصل بشبكة ", "Connected to ") + ssid
        }
        Reply(label, Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا حالة الواي فاي", "I can't read Wi-Fi status"))
    }
}

private fun Context.wifiScan(): Reply {
    if (!hasPerm("android.permission.NEARBY_WIFI_DEVICES") && !hasPerm("android.permission.ACCESS_FINE_LOCATION")) {
        return fail(tr("محتاجة إذن الشبكات القريبة والموقع. فعّلهم من الصلاحيات.", "I need Nearby devices and Location permissions."))
    }
    val w = wifi() ?: return fail(tr("مفيش واي فاي", "No Wi-Fi"))
    return try {
        @Suppress("DEPRECATION")
        val results = w.scanResults ?: emptyList()
        if (results.isEmpty()) return Reply(tr("مفيش شبكات ظاهرة دلوقتي", "No visible networks right now"), Mood.Speaking)
        val names = results.map { it.SSID }.filter { it.isNotBlank() }.distinct().take(8)
        Reply(tr("الشبكات القريبة: ", "Nearby networks: ") + names.joinToString(" • "), Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أمسح الشبكات", "I can't scan networks"))
    }
}

private fun Context.wifiToggle(): Reply {
    val w = wifi() ?: return fail(tr("مفيش واي فاي", "No Wi-Fi"))
    // على Android 10+ التبديل الصامت ممنوع، نفتح الإعدادات
    return openSystemSetting(Settings.ACTION_WIFI_SETTINGS, tr("فتحت إعدادات الواي فاي، بدّله بنفسك", "Opened Wi-Fi settings, change it yourself"))
}

private fun Context.wifiDisconnect(): Reply {
    if(android.os.Build.VERSION.SDK_INT>=29)return wifiToggle()
    val w = wifi() ?: return fail(tr("مفيش واي فاي", "No Wi-Fi"))
    return if (runCatching { w.disconnect() }.getOrDefault(false)) {
        Reply(tr("قطعت اتصال الواي فاي", "Disconnected Wi-Fi"), Mood.Wink)
    } else fail(tr("مش قادرة أقطع الواي فاي", "I can't disconnect Wi-Fi"))
}

private fun Context.btStatus(): Reply {
    val a = btAdapter() ?: return fail(tr("مفيش بلوتوث على الجهاز", "No Bluetooth on this device"))
    return try {
        val on = a.isEnabled
        val label = if (on) {
            val paired = a.bondedDevices?.size ?: 0
            tr("البلوتوث شغال • ", "Bluetooth on • ") + paired + tr(" جهاز مقترن", " paired devices")
        } else tr("البلوتوث مقفول", "Bluetooth off")
        Reply(label, Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا حالة البلوتوث", "I can't read Bluetooth status"))
    }
}

private fun Context.btPaired(): Reply {
    val a = btAdapter() ?: return fail(tr("مفيش بلوتوث", "No Bluetooth"))
    if (!hasPerm("android.permission.BLUETOOTH_CONNECT")) return fail(tr("محتاجة إذن اتصال البلوتوث", "I need Bluetooth connect permission"))
    return try {
        @Suppress("MissingPermission")
        val devices = a.bondedDevices ?: emptySet()
        if (devices.isEmpty()) Reply(tr("مفيش أجهزة مقترنة", "No paired devices"), Mood.Speaking)
        else Reply(tr("الأجهزة المقترنة: ", "Paired devices: ") + devices.map { it.name ?: it.address }.joinToString(" • "), Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا الأجهزة المقترنة", "I can't read paired devices"))
    }
}

private fun Context.btConnected(): Reply {
    val bm = getSystemService(BluetoothManager::class.java) ?: return fail(tr("مفيش بلوتوث", "No Bluetooth"))
    if (!hasPerm("android.permission.BLUETOOTH_CONNECT")) return fail(tr("محتاجة إذن اتصال البلوتوث", "I need Bluetooth connect permission"))
    return try {
        @Suppress("MissingPermission")
        val devices = bm.getConnectedDevices(BluetoothProfile.GATT) ?: emptyList()
        if (devices.isEmpty()) Reply(tr("مفيش أجهزة متصلة ظاهرة", "No visible connected devices"), Mood.Speaking)
        else Reply(tr("المتصل: ", "Connected: ") + devices.map { it.name ?: it.address }.joinToString(" • "), Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا الأجهزة المتصلة", "I can't read connected devices"))
    }
}

private fun Context.btToggle(on: Boolean): Reply {
    if(android.os.Build.VERSION.SDK_INT>=33)return openSystemSetting(Settings.ACTION_BLUETOOTH_SETTINGS,tr("غيّر حالة البلوتوث من الإعدادات","Change Bluetooth in Settings"))
    val a = btAdapter() ?: return fail(tr("مفيش بلوتوث", "No Bluetooth"))
    if (!hasPerm("android.permission.BLUETOOTH_CONNECT")) return fail(tr("محتاجة إذن اتصال البلوتوث", "I need Bluetooth connect permission"))
    return try {
        @Suppress("MissingPermission")
        val ok = if (on) a.enable() else a.disable()
        if(!ok)return fail("النظام رفض تغيير البلوتوث")
        Reply(if (on) tr("طلبت فتح البلوتوث", "Requested Bluetooth on") else tr("طلبت قفل البلوتوث", "Requested Bluetooth off"), Mood.Wink)
    } catch (_: Exception) {
        // على Android 13+ التبديل الصامت ممنوع، نفتح الإعدادات
        openSystemSetting(Settings.ACTION_BLUETOOTH_SETTINGS, tr("فتحت إعدادات البلوتوث، بدّله بنفسك", "Opened Bluetooth settings, change it yourself"))
    }
}

private fun Context.currentLocation(): Reply {
    if (!hasPerm("android.permission.ACCESS_FINE_LOCATION") && !hasPerm("android.permission.ACCESS_COARSE_LOCATION")) {
        return fail(tr("محتاجة إذن الموقع. فعّله من الصلاحيات.", "I need Location permission."))
    }
    val lm = getSystemService(LocationManager::class.java) ?: return fail(tr("مفيش خدمة موقع", "No location service"))
    return try {
        @Suppress("MissingPermission")
        val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        if (loc == null) {
            Reply(tr("مش لاقية موقع محفوظ، افتحي الموقع الأول", "No cached location, enable location first"), Mood.Confused)
        } else {
            val lat = String.format(java.util.Locale.ROOT, "%.4f", loc.latitude)
            val lon = String.format(java.util.Locale.ROOT, "%.4f", loc.longitude)
            Reply(tr("موقعك: خط عرض $lat وخط طول $lon", "Location: $lat, $lon"), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا الموقع", "I can't read location"))
    }
}

fun Context.networkTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // واي فاي
    if (line.contains("واي فاي") || line.contains("وايفاي") || line.contains("wifi") || line.contains("النت اللاسلكي")) {
        return when {
            line.contains("مسح") || line.contains("الشبكات القريبه") || line.contains("الشبكات القريبة") || line.contains("شبكات قريبه") -> guarded("wifi_scan_networks", command) { wifiScan() }
            line.contains("اقطع") || line.contains("افصل") || line.contains("قطع") -> guarded("wifi_disconnect", command) { wifiDisconnect() }
            line.contains("شغل") || line.contains("افتح") || line.contains("فعل") -> guarded("wifi_set_enabled", command) { wifiToggle() }
            line.contains("قفل") || line.contains("طفي") || line.contains("اقفل") -> guarded("wifi_set_enabled", command) { wifiToggle() }
            else -> guarded("wifi_status", command) { wifiStatus() }
        }
    }

    // بلوتوث
    if (line.contains("بلوتوث") || line.contains("bluetooth")) {
        return when {
            line.contains("مقترن") || line.contains("الاجهزه المقترنه") -> guarded("bluetooth_paired_devices", command) { btPaired() }
            line.contains("متصل") -> guarded("bluetooth_connected_devices", command) { btConnected() }
            line.contains("قريب") || line.contains("مسح") -> guarded("bluetooth_nearby_devices", command) { openSystemSetting(Settings.ACTION_BLUETOOTH_SETTINGS, tr("فتحت إعدادات البلوتوث للمسح", "Opened Bluetooth settings to scan")) }
            line.contains("شغل") || line.contains("افتح") || line.contains("فعل") -> guarded("open_bluetooth", command) { btToggle(true) }
            line.contains("قفل") || line.contains("طفي") || line.contains("اقفل") -> guarded("close_bluetooth", command) { btToggle(false) }
            else -> guarded("bluetooth_state", command) { btStatus() }
        }
    }

    // الموقع
    if (line in setOf("فين انا", "فين أنا", "موقعي", "موقعك", "الموقع الحالي", "انا فين", "أنا فين") || line.contains("الموقع الحالي") || line.contains("موقعي الحالي")) {
        return guarded("get_location", command) { currentLocation() }
    }

    return null
}
