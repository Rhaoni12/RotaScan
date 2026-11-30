package br.com.rmax9k.rotascan.export

import android.content.Context
import br.com.rmax9k.rotascan.data.PackageEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CircuitCsvExporter {

    fun export(context: Context, packages: List<PackageEntity>): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        val file = File(dir, "RotaScan_Circuit_$stamp.csv")

        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append("Address,City,State,Postal Code,Country,Notes,Recipient Name\n")

        packages.forEachIndexed { index, pkg ->
            val address = if (pkg.number.isNotBlank()) {
                "${pkg.street.trim()}, ${pkg.number.trim()}"
            } else {
                pkg.street.trim()
            }

            val formattedCep = formatCep(pkg.postalCode)
            val notesParts = mutableListOf<String>()
            if (pkg.packageCount > 1) {
                notesParts.add("[${pkg.packageCount} PACOTES]")
            }
            if (pkg.complement.isNotBlank()) notesParts.add(pkg.complement.trim())
            if (pkg.neighborhood.isNotBlank()) notesParts.add("Bairro: ${pkg.neighborhood.trim()}")
            if (pkg.packageCode.isNotBlank()) notesParts.add("Cod: ${pkg.packageCode.trim()}")
            notesParts.add("Parada #${index + 1}")

            val row = listOf(
                address,
                pkg.city.trim(),
                pkg.state.trim().uppercase(),
                formattedCep,
                "Brasil",
                notesParts.joinToString(" - "),
                pkg.recipientName.trim()
            ).joinToString(",") { escapeCsv(it) }

            sb.append(row).append("\n")
        }

        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    private fun escapeCsv(value: String): String {
        val clean = value.replace("\n", " ").replace("\r", " ").replace("\"", "\"\"")
        return "\"$clean\""
    }

    private fun formatCep(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length == 8) "${digits.substring(0, 5)}-${digits.substring(5)}" else raw
    }
}
