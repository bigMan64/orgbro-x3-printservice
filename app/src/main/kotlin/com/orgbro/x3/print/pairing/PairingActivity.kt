package com.orgbro.x3.print.pairing

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.ParcelUuid
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.orgbro.print.core.BleUuids
import com.orgbro.x3.print.R

class PairingActivity : Activity() {

    private lateinit var registry: PrinterRegistry
    private lateinit var statusView: TextView
    private lateinit var densityBar: SeekBar
    private lateinit var densityValue: TextView

    private val cdm: CompanionDeviceManager by lazy {
        getSystemService(CompanionDeviceManager::class.java)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registry = PrinterRegistry(this)
        buildUi()
        requestBluetoothPermissions()
    }

    private fun buildUi() {
        val padding = (16 * resources.displayMetrics.density).toInt()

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

        val associateButton = Button(this).apply {
            setText(R.string.pair_button)
            setOnClickListener { startAssociation() }
        }
        root.addView(associateButton)

        setContentView(root)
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

    private fun onPermissionsGranted() {
        if (registry.isAssociated()) {
            val name = registry.resolveDevice()?.name ?: getString(R.string.printer_name)
            statusView.text = getString(R.string.status_associated, name)
        } else {
            statusView.setText(R.string.status_associating)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAssociation() {
        val scanFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid.fromString(BleUuids.PRINTER_SERVICE))
            .build()

        val leFilter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(scanFilter)
            .build()

        val request = AssociationRequest.Builder()
            .addDeviceFilter(leFilter)
            .build()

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
            mainHandler()
        )
    }

    private fun mainHandler() = android.os.Handler(mainLooper)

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

    companion object {
        private const val REQUEST_PERMISSIONS = 1
        private const val REQUEST_ASSOCIATION = 2

        private val PERMISSIONS = arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        )

        fun launch(context: Context, device: BluetoothDevice? = null) {
            context.startActivity(Intent(context, PairingActivity::class.java))
        }
    }
}
