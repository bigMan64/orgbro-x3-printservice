package com.orgbro.x3.print.pairing

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.orgbro.x3.print.R
import com.orgbro.x3.print.ble.PrinterScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.regex.Pattern

class PairingActivity : Activity() {

    private lateinit var registry: PrinterRegistry
    private lateinit var statusView: TextView
    private lateinit var densityBar: SeekBar
    private lateinit var densityValue: TextView
    private lateinit var diagnosticView: TextView

    private val cdm: CompanionDeviceManager by lazy {
        getSystemService(CompanionDeviceManager::class.java)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var diagnosticJob: Job? = null
    private var scanner: PrinterScanner? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registry = PrinterRegistry(this)
        buildUi()
        requestBluetoothPermissions()
    }

    private fun buildUi() {
        val dp = resources.displayMetrics.density
        val padding = (16 * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }

        statusView = TextView(this).apply {
            setText(R.string.status_associating)
        }
        root.addView(statusView)

        densityValue = TextView(this).apply {
            text = PrinterRegistry.loadDensity(this@PairingActivity).toString()
        }

        densityBar = SeekBar(this).apply {
            max = PrintSettings.DENSITY_MAX
            progress = PrinterRegistry.loadDensity(this@PairingActivity)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    densityValue.text = value.toString()
                }

                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }

        root.addView(TextView(this).apply { setText(R.string.density_label) })
        root.addView(densityBar)
        root.addView(densityValue)

        root.addView(button(R.string.pair_button) { startAssociationByName() })
        root.addView(button(R.string.bonded_button) { pickBondedDevice() })
        root.addView(button(R.string.diagnostic_button) { toggleDiagnosticScan() })

        diagnosticView = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply {
            addView(diagnosticView)
            minimumHeight = (200 * dp).toInt()
        }
        root.addView(scroll)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun button(labelRes: Int, onClick: () -> Unit): Button =
        Button(this).apply {
            setText(labelRes)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setOnClickListener { onClick() }
        }

    private fun requestBluetoothPermissions() {
        val needed = PERMISSIONS.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) {
            onPermissionsGranted()
        } else {
            requestPermissions(needed.toTypedArray(), REQUEST_PERMISSIONS)
        }
    }

    private fun hasPermissions(): Boolean = PERMISSIONS.all {
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    private fun onPermissionsGranted() {
        val device = registry.resolveDevice()
        if (device != null) {
            statusView.text = getString(
                R.string.status_associated,
                device.name ?: getString(R.string.printer_name)
            )
        } else {
            statusView.setText(R.string.status_associating)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAssociationByName() {
        if (!hasPermissions()) {
            requestBluetoothPermissions()
            return
        }
        val nameFilter = BluetoothLeDeviceFilter.Builder()
            .setNamePattern(PRINTER_NAME_PATTERN)
            .build()

        val request = AssociationRequest.Builder()
            .addDeviceFilter(nameFilter)
            .build()

        associate(request)
    }

    private fun associate(request: AssociationRequest) {
        cdm.associate(
            request,
            object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) {
                    startIntentSenderForResult(
                        intentSender,
                        REQUEST_ASSOCIATION,
                        null,
                        0,
                        0,
                        0
                    )
                }

                override fun onAssociationCreated(associationInfo: AssociationInfo) {
                    registry.saveAssociation(associationInfo)
                    val name = associationInfo.associatedDevice?.bluetoothDevice?.name
                        ?: getString(R.string.printer_name)
                    runOnUiThread {
                        statusView.text = getString(R.string.status_associated, name)
                        Toast.makeText(
                            this@PairingActivity,
                            getString(R.string.status_saved),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                override fun onFailure(error: CharSequence?) {
                    runOnUiThread {
                        statusView.text = getString(
                            R.string.status_association_failed,
                            error ?: "desconocido"
                        )
                    }
                }
            },
            android.os.Handler(mainLooper)
        )
    }

    @SuppressLint("MissingPermission")
    private fun pickBondedDevice() {
        if (!hasPermissions()) {
            requestBluetoothPermissions()
            return
        }
        val bonded = registry.bluetoothAdapter()?.bondedDevices.orEmpty()
            .sortedBy { it.name?.lowercase() ?: "~" }
        if (bonded.isEmpty()) {
            statusView.text = getString(R.string.status_association_failed, "sin dispositivos emparejados")
            return
        }

        val labels = bonded.map { d -> "${d.name ?: "(sin nombre)"} — ${d.address}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.bonded_button)
            .setItems(labels) { _, which ->
                val device = bonded[which]
                registry.saveManualDevice(device)
                statusView.text = getString(
                    R.string.status_associated,
                    device.name ?: device.address
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun toggleDiagnosticScan() {
        if (diagnosticJob?.isActive == true) {
            diagnosticJob?.cancel()
            diagnosticJob = null
            appendDiagnostic("— escaneo detenido —")
            return
        }
        if (!hasPermissions()) {
            requestBluetoothPermissions()
            return
        }

        diagnosticView.text = ""
        appendDiagnostic("Escaneo sin filtro (15 s)… enciende la impresora y asegúrate de que el teléfono NO esté conectado a ella.")

        val leScanner = PrinterScanner(this)
        scanner = leScanner
        diagnosticJob = scope.launch {
            runCatching {
                leScanner.scanAll().collect { found ->
                    val uuids = if (found.serviceUuids.isEmpty()) "(sin UUIDs anunciados)" else found.serviceUuids.joinToString()
                    appendDiagnostic("${found.name ?: "(sin nombre)"} | ${found.device.address} | ${found.rssi} dBm | $uuids")
                }
            }.onFailure { appendDiagnostic("ERROR de escaneo: ${it.message}") }
            appendDiagnostic("— escaneo terminado —")
        }
        android.os.Handler(mainLooper).postDelayed({
            if (diagnosticJob?.isActive == true) {
                diagnosticJob?.cancel()
                diagnosticJob = null
                appendDiagnostic("— escaneo terminado —")
            }
        }, 15_000)
    }

    private fun appendDiagnostic(line: String) {
        runOnUiThread {
            diagnosticView.append(line + "\n")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_ASSOCIATION && resultCode == RESULT_OK) {
            val association = cdm.myAssociations.firstOrNull()
            if (association != null) {
                registry.saveAssociation(association)
                onPermissionsGranted()
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS &&
            grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        ) {
            onPermissionsGranted()
        } else {
            statusView.setText(R.string.status_waiting_permissions)
        }
    }

    override fun onDestroy() {
        diagnosticJob?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ORGBRO_X3"
        private const val REQUEST_PERMISSIONS = 1
        private const val REQUEST_ASSOCIATION = 2

        private val PERMISSIONS = arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        )

        val PRINTER_NAME_PATTERN: Pattern = Pattern.compile("(?i).*(x3|orgbro).*")
    }
}
