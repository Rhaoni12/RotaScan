package br.com.rmax9k.rotascan.ocr

class FrameConsensus(private val requiredHits: Int = 3) {
    private var lastKey: String = ""
    private var hitCount: Int = 0

    fun evaluate(parsed: ParsedAddress): Boolean {
        // Exige que o OCR tenha lido a RUA antes de travar (evita travar só com CEP genérico)
        if (parsed.street.length < 4) {
            reset()
            return false
        }

        val key = "STR:${parsed.street.lowercase()}|NUM:${parsed.number}|CEP:${parsed.postalCode}"

        if (key == lastKey) {
            hitCount++
        } else {
            lastKey = key
            hitCount = 1
        }

        return hitCount >= requiredHits
    }

    fun reset() {
        lastKey = ""
        hitCount = 0
    }
}
