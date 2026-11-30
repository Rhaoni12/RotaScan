package br.com.rmax9k.rotascan.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class CepResult(
    val street: String,
    val neighborhood: String,
    val city: String,
    val state: String,
    val source: String // "CACHE" ou "ONLINE"
)

class CepRepository(private val cepDao: CepCacheDao) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .callTimeout(2500, TimeUnit.MILLISECONDS)
        .build()

    suspend fun lookup(rawCep: String): CepResult? = withContext(Dispatchers.IO) {
        val cleanCep = rawCep.filter { it.isDigit() }
        if (cleanCep.length != 8) return@withContext null

        // Camada 1: Cache Local (1ms)
        cepDao.findByCep(cleanCep)?.let { cached ->
            return@withContext CepResult(
                street = cached.street,
                neighborhood = cached.neighborhood,
                city = cached.city,
                state = cached.state,
                source = "CACHE"
            )
        }

        // Camada 2: Online (BrasilAPI -> Fallback ViaCEP)
        val online = fetchBrasilApi(cleanCep) ?: fetchViaCep(cleanCep)
        if (online != null) {
            cepDao.insert(
                CepCacheEntity(
                    cep = cleanCep,
                    street = online.street,
                    neighborhood = online.neighborhood,
                    city = online.city,
                    state = online.state
                )
            )
            return@withContext online
        }

        null
    }

    private fun fetchBrasilApi(cep: String): CepResult? {
        return try {
            val req = Request.Builder().url("https://brasilapi.com.br/api/cep/v2/$cep").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val json = JSONObject(body)
                val street = json.optString("street", "")
                val city = json.optString("city", "")
                val state = json.optString("state", "")
                if (city.isBlank()) return null
                CepResult(
                    street = street,
                    neighborhood = json.optString("neighborhood", ""),
                    city = city,
                    state = state,
                    source = "ONLINE"
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchViaCep(cep: String): CepResult? {
        return try {
            val req = Request.Builder().url("https://viacep.com.br/ws/$cep/json/").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val json = JSONObject(body)
                if (json.optBoolean("erro", false)) return null
                val city = json.optString("localidade", "")
                if (city.isBlank()) return null
                CepResult(
                    street = json.optString("logradouro", ""),
                    neighborhood = json.optString("bairro", ""),
                    city = city,
                    state = json.optString("uf", ""),
                    source = "ONLINE"
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
