package br.com.rmax9k.rotascan.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.util.Size
import android.view.MotionEvent
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import java.util.concurrent.TimeUnit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import br.com.rmax9k.rotascan.data.AppDatabase
import br.com.rmax9k.rotascan.data.CepRepository
import br.com.rmax9k.rotascan.data.PackageEntity
import br.com.rmax9k.rotascan.databinding.ActivityMainBinding
import br.com.rmax9k.rotascan.ocr.OcrAnalyzer
import br.com.rmax9k.rotascan.ocr.ParsedAddress
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var db: AppDatabase
    private lateinit var cepRepo: CepRepository

    private var camera: Camera? = null
    private var torchEnabled = false
    private var isPaused = false
    private var currentSource = "OCR"
    private var currentValidated = false
    private var currentNeighborhood = ""
    private var ocrAnalyzer: OcrAnalyzer? = null

    private val toneGen by lazy { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera()
        else Toast.makeText(this, "Permissão de câmera necessária.", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        db = AppDatabase.getInstance(this)
        cepRepo = CepRepository(db.cepCacheDao())
        cameraExecutor = Executors.newSingleThreadExecutor()

        lifecycleScope.launch {
            db.packageDao().getCountFlow().collectLatest { count ->
                binding.tvCounter.text = "$count pacotes"
            }
        }

        binding.btnTorch.setOnClickListener {
            torchEnabled = !torchEnabled
            camera?.cameraControl?.enableTorch(torchEnabled)
        }

        binding.btnOpenList.setOnClickListener {
            startActivity(Intent(this, ListActivity::class.java))
        }

        binding.btnDiscard.setOnClickListener {
            resumeScanning()
        }

        binding.btnConfirm.setOnClickListener {
            saveCurrentPackage()
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = binding.previewView.surfaceProvider
            }

            ocrAnalyzer = OcrAnalyzer(
                isPaused = { isPaused },
                onAddressLocked = { parsed ->
                    runOnUiThread { onAddressCaptured(parsed) }
                }
            )

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1920, 1080),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(cameraExecutor, ocrAnalyzer!!) }

            provider.unbindAll()
            camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)

            // Zoom leve padrão (1.5x) para nitidez sem sombra do celular
            val maxZoom = camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 1.5f
            camera?.cameraControl?.setZoomRatio(1.5f.coerceAtMost(maxZoom))

            // Toque na tela para refocar instantaneamente na etiqueta
            binding.previewView.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    val point = binding.previewView.meteringPointFactory.createPoint(event.x, event.y)
                    val action = FocusMeteringAction.Builder(point)
                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                        .build()
                    camera?.cameraControl?.startFocusAndMetering(action)
                }
                true
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onAddressCaptured(parsed: ParsedAddress) {
        isPaused = true
        toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 120)

        currentSource = "OCR"
        currentValidated = false
        currentNeighborhood = parsed.neighborhood

        binding.etCep.setText(parsed.postalCode)
        binding.etStreet.setText(parsed.street)
        binding.etNumber.setText(parsed.number)
        binding.etComplement.setText(parsed.complement)
        binding.etCity.setText(parsed.city)
        binding.etState.setText(parsed.state)
        binding.etRecipient.setText(parsed.recipientName)

        binding.tvValidationBadge.text = "Validando CEP..."
        binding.tvValidationBadge.setTextColor(Color.parseColor("#E65100"))
        binding.confirmCard.visibility = View.VISIBLE

        if (parsed.postalCode.isNotBlank()) {
            lifecycleScope.launch {
                val result = cepRepo.lookup(parsed.postalCode)
                if (result != null) {
                    // Nunca sobrescreve dados já identificados pelo OCR; apenas complementa campos vazios
                    if (binding.etStreet.text.isNullOrBlank() && result.street.isNotBlank()) {
                        binding.etStreet.setText(result.street)
                    }
                    if (binding.etCity.text.isNullOrBlank() && result.city.isNotBlank()) {
                        binding.etCity.setText(result.city)
                    }
                    if (binding.etState.text.isNullOrBlank() && result.state.isNotBlank()) {
                        binding.etState.setText(result.state)
                    }
                    if (currentNeighborhood.isBlank() && result.neighborhood.isNotBlank()) {
                        currentNeighborhood = result.neighborhood
                    }
                    val isGenericCep = result.street.isBlank()
                    currentSource = if (isGenericCep) "${result.source} (Genérico)" else result.source
                    currentValidated = true
                    binding.tvValidationBadge.text = if (isGenericCep) {
                        "CEP Genérico Válido — Endereço mantido do OCR"
                    } else {
                        "CEP Validado (${result.source})"
                    }
                    binding.tvValidationBadge.setTextColor(Color.parseColor("#2E7D32"))
                } else {
                    binding.tvValidationBadge.text = "Offline / CEP não encontrado (OCR)"
                    binding.tvValidationBadge.setTextColor(Color.parseColor("#D84315"))
                }
            }
        } else {
            binding.tvValidationBadge.text = "Sem CEP detectado — confira os dados"
            binding.tvValidationBadge.setTextColor(Color.parseColor("#D84315"))
        }
    }

    private fun saveCurrentPackage() {
        val street = binding.etStreet.text.toString().trim()
        val number = binding.etNumber.text.toString().trim()
        if (street.isBlank()) {
            binding.etStreet.error = "Informe a rua"
            return
        }

        val pkg = PackageEntity(
            street = street,
            number = number,
            complement = binding.etComplement.text.toString().trim(),
            neighborhood = currentNeighborhood,
            city = binding.etCity.text.toString().trim(),
            state = binding.etState.text.toString().trim().uppercase(),
            postalCode = binding.etCep.text.toString().trim(),
            recipientName = binding.etRecipient.text.toString().trim(),
            packageCode = "",
            isValidated = currentValidated,
            validationSource = currentSource
        )

        lifecycleScope.launch {
            val existing = db.packageDao().findDuplicate(pkg.street, pkg.number, pkg.recipientName)
            if (existing != null) {
                val newTotal = existing.packageCount + 1
                db.packageDao().update(existing.copy(packageCount = newTotal))
                val label = pkg.recipientName.ifBlank { pkg.street }
                Toast.makeText(this@MainActivity, "+1 pacote para $label (Total: $newTotal)", Toast.LENGTH_SHORT).show()
            } else {
                db.packageDao().insert(pkg)
            }
            resumeScanning()
        }
    }

    private fun resumeScanning() {
        binding.confirmCard.visibility = View.GONE
        ocrAnalyzer?.resetConsensus()
        isPaused = false
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        toneGen.release()
    }
}
