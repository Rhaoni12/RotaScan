package br.com.rmax9k.rotascan.ui

import android.content.Intent
import android.os.Bundle
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import br.com.rmax9k.rotascan.data.AppDatabase
import br.com.rmax9k.rotascan.data.CepRepository
import br.com.rmax9k.rotascan.databinding.ActivityListBinding
import br.com.rmax9k.rotascan.export.CircuitCsvExporter
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private lateinit var db: AppDatabase
    private lateinit var cepRepo: CepRepository
    private lateinit var adapter: PackageAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        db = AppDatabase.getInstance(this)
        cepRepo = CepRepository(db.cepCacheDao())

        adapter = PackageAdapter { pkg ->
            lifecycleScope.launch { db.packageDao().delete(pkg) }
        }

        binding.rvPackages.layoutManager = LinearLayoutManager(this)
        binding.rvPackages.adapter = adapter

        lifecycleScope.launch {
            db.packageDao().getAllFlow().collectLatest { list ->
                binding.tvListTitle.text = "Lote Atual (${list.size})"
                adapter.submitList(list)
            }
        }

        binding.btnValidatePending.setOnClickListener {
            validatePendingItems()
        }

        binding.btnClearAll.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Limpar lote?")
                .setMessage("Todos os pacotes bipados serão apagados.")
                .setPositiveButton("Apagar") { _, _ ->
                    lifecycleScope.launch { db.packageDao().deleteAll() }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        binding.btnExportCircuit.setOnClickListener {
            exportAndShare()
        }
    }

    private fun validatePendingItems() {
        lifecycleScope.launch {
            val pending = db.packageDao().getPendingValidation()
            if (pending.isEmpty()) {
                Toast.makeText(this@ListActivity, "Nenhum item pendente com CEP.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            var updated = 0
            for (pkg in pending) {
                val res = cepRepo.lookup(pkg.postalCode)
                if (res != null) {
                    db.packageDao().update(
                        pkg.copy(
                            street = pkg.street.ifBlank { res.street },
                            neighborhood = pkg.neighborhood.ifBlank { res.neighborhood },
                            city = pkg.city.ifBlank { res.city },
                            state = pkg.state.ifBlank { res.state },
                            isValidated = true,
                            validationSource = if (res.street.isBlank()) "${res.source} (Genérico)" else res.source
                        )
                    )
                    updated++
                }
            }
            Toast.makeText(this@ListActivity, "$updated de ${pending.size} validados.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun exportAndShare() {
        lifecycleScope.launch {
            val list = db.packageDao().getAllSync()
            if (list.isEmpty()) {
                Toast.makeText(this@ListActivity, "Nenhum pacote para exportar.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val file = CircuitCsvExporter.export(this@ListActivity, list)
            val uri = FileProvider.getUriForFile(this@ListActivity, "$packageName.fileprovider", file)

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Enviar CSV para o Circuit"))
        }
    }
}
