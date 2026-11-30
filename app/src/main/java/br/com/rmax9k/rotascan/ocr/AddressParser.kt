package br.com.rmax9k.rotascan.ocr

data class ParsedAddress(
    val street: String = "",
    val number: String = "",
    val complement: String = "",
    val neighborhood: String = "",
    val city: String = "",
    val state: String = "",
    val postalCode: String = "",
    val recipientName: String = "",
    val rawText: String = ""
)

object AddressParser {

    private val cepRegex = Regex("""\b([\dOoIlSsB]{5})[\s-]?([\dOoIlSsB]{3})\b""")
    private val recipientLabelRegex = Regex("""^(?:DESTINAT[AÁ]RIO|DEST\.?|NOME)\s*[:.-]?\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val addressLabelRegex = Regex("""^(?:ENDERE[CÇ]O|END\.?|LOGRADOURO)\s*[:.-]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val complementLabelRegex = Regex("""^(?:COMPLEMENTO|COMP\.?|REF\.?|REFER[EÊ]NCIA)\s*[:.-]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val bairroLabelRegex = Regex("""^(?:BAIRRO|B\.?)\s*[:.-]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val cityLabelCleanRegex = Regex("""^(?:CIDADE|MUNIC[IÍ]PIO)\s*[:.-]?\s*""", RegexOption.IGNORE_CASE)

    private val streetPrefixRegex = Regex(
        """^(RUA|R\.|AV\.?|AVENIDA|TRAVESSA|TV\.?|ALAMEDA|AL\.?|RODOVIA|ROD\.?|ESTRADA|EST\.?|PRA[CÇ]A|P[CÇ]A\.?|QUADRA|QD\.?|CONJUNTO|CONJ\.?|VILA|BECO|SERVID[AÃ]O|LOTEAMENTO|LOT\.?|CONDOM[IÍ]NIO|COND\.?|S[IÍ]TIO|CH[AÁ]CARA|FAZENDA|VIA|LARGO|PASSAGEM|CAMINHO|SETOR)\b.*""",
        RegexOption.IGNORE_CASE
    )
    private val ignoreLineRegex = Regex("""^(MERCADO\s*LIVRE|ENVIOS|FLEX|FULL|SHOPEE|AMAZON|CORREIOS|JADLOG|REMETENTE|CEP\b|NF\b|PEDIDO|VOL\.?)""", RegexOption.IGNORE_CASE)

    private val ufList = setOf(
        "AC","AL","AP","AM","BA","CE","DF","ES","GO","MA","MT","MS","MG",
        "PA","PB","PR","PE","PI","RJ","RN","RS","RO","RR","SC","SP","SE","TO"
    )
    private val cityStateRegex = Regex("""([A-Za-zÀ-ÿ\s]{2,})[\s,/-]+([A-Za-z]{2})\b""")

    fun parse(fullText: String): ParsedAddress {
        val lines = fullText.lines()
            .map { it.trim() }
            .filter { it.length >= 2 }

        var recipient = ""
        var street = ""
        var number = ""
        var neighborhood = ""
        var complement = ""
        var city = ""
        var state = ""

        val cepMatch = cepRegex.find(fullText)
        val cep = cepMatch?.let {
            val p1 = fixThermalDigits(it.groupValues[1]).filter { c -> c.isDigit() }
            val p2 = fixThermalDigits(it.groupValues[2]).filter { c -> c.isDigit() }
            if (p1.length == 5 && p2.length == 3) "$p1-$p2" else ""
        } ?: ""

        val usedIndices = mutableSetOf<Int>()
        var streetLineIndex = -1

        // 1. Extração prioritária por rótulos explícitos
        for ((idx, line) in lines.withIndex()) {
            recipientLabelRegex.find(line)?.let {
                val inlineName = it.groupValues[1].trim()
                if (inlineName.length >= 2) {
                    recipient = inlineName
                    usedIndices.add(idx)
                } else if (idx + 1 < lines.size) {
                    recipient = lines[idx + 1].trim()
                    usedIndices.add(idx)
                    usedIndices.add(idx + 1)
                }
                return@let
            }
            complementLabelRegex.find(line)?.let {
                complement = it.groupValues[1].trim()
                usedIndices.add(idx)
                return@let
            }
            bairroLabelRegex.find(line)?.let {
                neighborhood = it.groupValues[1].trim()
                usedIndices.add(idx)
                return@let
            }
            addressLabelRegex.find(line)?.let {
                val rawAddr = it.groupValues[1].trim()
                val (s, n, extra) = splitStreetNumberExtra(rawAddr)
                street = s
                number = n
                if (extra.isNotBlank() && neighborhood.isBlank()) {
                    neighborhood = extra
                }
                streetLineIndex = idx
                usedIndices.add(idx)
                return@let
            }
        }

        // 2. Extrair Cidade e UF (aceita "Cidade Vassouras / rj" ou "Vassouras - RJ")
        for ((idx, line) in lines.withIndex()) {
            if (idx in usedIndices || cepRegex.containsMatchIn(line)) continue
            val cleaned = line.replace(cityLabelCleanRegex, "").trim()
            val match = cityStateRegex.find(cleaned)
            if (match != null) {
                val uf = match.groupValues[2].uppercase()
                if (uf in ufList) {
                    city = match.groupValues[1].trim(' ', ',', '-', '/')
                    state = uf
                    usedIndices.add(idx)
                    break
                }
            }
        }

        // 3. Fallback para Logradouro (se não veio com rótulo "Endereço:")
        if (street.isBlank()) {
            for ((idx, line) in lines.withIndex()) {
                if (idx in usedIndices || cepRegex.containsMatchIn(line) || ignoreLineRegex.containsMatchIn(line)) continue
                if (streetPrefixRegex.matches(line)) {
                    val (s, n, extra) = splitStreetNumberExtra(line)
                    street = s
                    number = n
                    if (extra.isNotBlank() && neighborhood.isBlank()) {
                        neighborhood = extra
                    }
                    streetLineIndex = idx
                    usedIndices.add(idx)
                    break
                }
            }
        }

        // 4. Fallback para Destinatário (linha livre acima da rua, sem números)
        if (recipient.isBlank() && streetLineIndex > 0) {
            val prevIdx = streetLineIndex - 1
            if (prevIdx !in usedIndices) {
                val candidate = lines[prevIdx]
                if (!candidate.any { it.isDigit() } && !ignoreLineRegex.containsMatchIn(candidate) && candidate.length in 4..50) {
                    recipient = candidate
                }
            }
        }

        return ParsedAddress(
            street = normalizeCase(street),
            number = if (number.equals("S/N", ignoreCase = true) || number.equals("SN", ignoreCase = true)) "S/N" else fixThermalDigits(number).uppercase(),
            complement = normalizeCase(complement),
            neighborhood = normalizeCase(neighborhood),
            city = normalizeCase(city),
            state = state.uppercase(),
            postalCode = cep,
            recipientName = normalizeCase(recipient),
            rawText = fullText
        )
    }

    
    private val lowercaseWords = setOf("de", "da", "do", "das", "dos", "e", "em", "na", "no", "com")

    private fun normalizeCase(text: String): String {
        if (text.isBlank()) return ""
        return text.trim().split(Regex("\\s+")).mapIndexed { index, word ->
            val lower = word.lowercase()
            if (index > 0 && lower in lowercaseWords) {
                lower
            } else {
                lower.replaceFirstChar { it.uppercase() }
            }
        }.joinToString(" ")
    }

    
    private fun fixThermalDigits(raw: String): String {
        return raw.map { ch ->
            when (ch) {
                'O', 'o', 'D', 'Q' -> '0'
                'I', 'l', '|' -> '1'
                'S', 's' -> '5'
                'B' -> '8'
                'Z', 'z' -> '2'
                else -> ch
            }
        }.joinToString("")
    }

    private fun splitStreetNumberExtra(raw: String): Triple<String, String, String> {
        // Suporta:
        // "Rua maria Cristina 58, itakamosi"
        // "avenida carlos eugenio mexias1566, itakamosi" (número colado)
        // "Rua X, 120"
        val regex = Regex("""^(.+?)(?:[,\s]+(?:N[º°.]?\s*)?|(?<=[A-Za-zÀ-ÿ]))(\d{1,5}[A-Za-z]?|S/?N)\b[,\s/-]*(.*)$""", RegexOption.IGNORE_CASE)
        val match = regex.find(raw)
        return if (match != null) {
            val street = match.groupValues[1].trim(' ', ',', '-')
            val number = match.groupValues[2].trim().uppercase()
            val extra = match.groupValues[3].trim(' ', ',', '-', '/')
            Triple(street, number, extra)
        } else {
            Triple(raw.trim(), "", "")
        }
    }
}
