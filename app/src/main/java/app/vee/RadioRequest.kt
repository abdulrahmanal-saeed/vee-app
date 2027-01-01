package app.vee

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.*
import android.content.*
import android.net.*
import android.net.wifi.WifiNetworkSpecifier
import android.os.*
import android.provider.Settings

@SuppressLint("MissingPermission")
class RadioRequest(private val a:Activity,private val valid:()->Boolean,private val report:(String)->Unit) {
    private val handler=Handler(Looper.getMainLooper())
    private val cm=a.getSystemService(ConnectivityManager::class.java)
    private val bt get()=a.getSystemService(BluetoothManager::class.java).adapter
    private var callback:ConnectivityManager.NetworkCallback?=null
    private var receiver:BroadcastReceiver?=null
    private var scanning=false
    private val devices=linkedMapOf<String,BluetoothDevice>()
    fun close(){
        handler.removeCallbacksAndMessages(null)
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback=null
        receiver?.let { runCatching { a.unregisterReceiver(it) } }
        receiver=null
        if(scanning)runCatching { bt?.cancelDiscovery() }
        scanning=false
        devices.clear()
    }
    fun wifi(name:String,password:String) {
        close()
        if(Build.VERSION.SDK_INT<29){
            a.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            return
        }
        require(name.isNotBlank() && name.toByteArray().size<=32)
        val builder=WifiNetworkSpecifier.Builder().setSsid(name)
        if(password.isNotEmpty())builder.setWpa2Passphrase(password)
        val request=NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(builder.build()).build()
        val cb=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){
                if(callback!==this)return
                if(!valid()){close();return}
                report("اتصال محلي مؤقت للتطبيق لحد ما تقفل الصفحة. مش تغيير لشبكة الإنترنت.")
            }
            override fun onUnavailable(){
                if(callback!==this)return
                close()
                report("الشبكة مش متاحة أو الطلب اترفض")
            }
            override fun onLost(network:Network){
                if(callback!==this)return
                close()
                report("انتهى الاتصال")
            }
        }
        callback=cb
        cm.requestNetwork(request,cb,handler,30000)
        report("راجع طلب الاتصال في أندرويد")
    }
    fun discover(update:(List<Pair<String,String>>)->Unit){
        close()
        val adapter=requireNotNull(bt)
        require(adapter.isEnabled && !adapter.isDiscovering)
        val watch=object:BroadcastReceiver(){
            override fun onReceive(context:Context,intent:Intent){
                if(receiver!==this || !valid())return
                runCatching {
                    if(intent.action==BluetoothAdapter.ACTION_DISCOVERY_FINISHED){
                        scanning=false
                        report("انتهى البحث • "+devices.size)
                        return
                    }
                    if(intent.action!=BluetoothDevice.ACTION_FOUND || devices.size>=40)return
                    @Suppress("DEPRECATION")
                    val device=intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                    devices[device.address]=device
                    update(devices.map { (mac,d)->mac to ((d.name ?: "Bluetooth")+" • "+mac.takeLast(5)) })
                }
            }
        }
        val filter=IntentFilter(BluetoothDevice.ACTION_FOUND).apply { addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED) }
        if(Build.VERSION.SDK_INT>=33)a.registerReceiver(watch,filter,Context.RECEIVER_EXPORTED)
        else a.registerReceiver(watch,filter)
        receiver=watch
        scanning=adapter.startDiscovery()
        if(!scanning){close();report("تعذّر بدء البحث");return}
        report("بدور على الأجهزة لمدة ١٥ ثانية")
        handler.postDelayed({if(scanning)runCatching { adapter.cancelDiscovery() }},15000)
    }
    fun pair(key:String){
        val d=devices[key] ?: return
        if(scanning)bt?.cancelDiscovery()
        if(d.bondState==BluetoothDevice.BOND_BONDED){report("الجهاز مقترن بالفعل");return}
        if(d.bondState!=BluetoothDevice.BOND_NONE || !valid())return
        if(!d.createBond()){report("النظام رفض بدء الاقتران");return}
        report("كمّل الاقتران من أندرويد")
        fun check(left:Int){
            if(!valid() || devices[key]!==d)return
            val state=runCatching { d.bondState }.getOrNull()
            when {
                state==BluetoothDevice.BOND_BONDED -> report("تم التأكد من الاقتران")
                left==0 -> report("مقدرتش أتأكد من الاقتران. راجع إعدادات البلوتوث")
                else -> handler.postDelayed({check(left-1)},1000)
            }
        }
        check(30)
    }
}
