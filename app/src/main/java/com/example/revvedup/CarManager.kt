package com.example.revvedup

import android.R.attr.apiKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONArray
import org.json.JSONObject

class CarManager {
    val okHttpClient: OkHttpClient

    init {
        val builder = OkHttpClient.Builder()
        builder.readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        val loggingInterceptor = HttpLoggingInterceptor()
        loggingInterceptor.level = HttpLoggingInterceptor.Level.BODY
        loggingInterceptor.redactHeader("X-API-Key")
        builder.addInterceptor(loggingInterceptor)
        okHttpClient = builder.build()
    }

    private fun getCarData(path: String, apiKey: String): JSONArray {
        Thread.sleep(400) // free plan allows 3 requests/second, so space the calls out

        val request = Request.Builder()
            .url("https://carspecsapi.com/api$path")
            .addHeader("X-API-Key", apiKey)
            .get()
            .build()

        val response: Response = okHttpClient.newCall(request).execute()
        val responseBody = response.body?.string()
        if (response.isSuccessful && !responseBody.isNullOrEmpty()) {
            return JSONObject(responseBody).optJSONArray("data") ?: JSONArray()
        } else {
            val errorCode = try {
                JSONObject(responseBody ?: "").optJSONObject("error")?.optString("code") ?: ""
            } catch (e: Exception) {
                ""
            }
            throw Exception("Request failed: ${response.code} $errorCode")
        }
    }

    suspend fun retrieveCars(make: String?, model: String?, year: Int?, apiKey: String): List<CarModel> = withContext(Dispatchers.IO) {
        val carList = mutableListOf<CarModel>()

        // find the make
        val makes = getCarData("/v2/cars/makes", apiKey)
        var makeId = ""
        var makeVal = make ?: ""
        for (i in 0 until makes.length()) {
            val currentMake = makes.getJSONObject(i)
            if (currentMake.optString("name").equals(make?.trim(), ignoreCase = true)) {
                makeId = currentMake.optString("id")
                makeVal = currentMake.optString("name")
                break
            }
        }
        android.util.Log.d("CarDebug", "makes=${makes.length()} makeId=$makeId")
        if (makeId.isEmpty()) return@withContext carList

        // find the model
        val models = getCarData("/v2/cars/makes/$makeId/models", apiKey)
        var modelId = ""
        var modelVal = model ?: ""
        val typedModel = (model ?: "").trim()
        val typedNoSpaces = typedModel.replace(" ", "")
        for (i in 0 until models.length()) {
            val currentModel = models.getJSONObject(i)
            val currentName = currentModel.optString("name")
            val nameNoSpaces = currentName.replace(" ", "")
            val allWordsMatch = typedModel.split(" ").all { currentName.contains(it, ignoreCase = true) }
            if (currentName.equals(typedModel, ignoreCase = true)) {
                modelId = currentModel.optString("id")
                modelVal = currentName
                break
            } else if (modelId.isEmpty() && (nameNoSpaces.contains(typedNoSpaces, ignoreCase = true) || allWordsMatch)) {
                modelId = currentModel.optString("id")
                modelVal = currentName
            }
        }
        android.util.Log.d("CarDebug", "models=${models.length()} modelId=$modelId")
        if (modelId.isEmpty()) return@withContext carList

        // find the generation
        val generations = getCarData("/v2/cars/models/$modelId/generations", apiKey)
        android.util.Log.d("CarDebug", "generations=${generations.length()}")
        for (i in 0 until generations.length()) {
            val currentGen = generations.getJSONObject(i)
            val genName = currentGen.optString("name", "")
            val yearFrom = currentGen.optInt("yearFrom")
            val yearTo = currentGen.optInt("yearTo", 9999)

            // only keep generations that were built in the year the user typed
            if (year != null && year > 0 && (year < yearFrom || year > yearTo)) continue

            val years = if (currentGen.has("yearTo")) "$yearFrom-${currentGen.optInt("yearTo")}" else "$yearFrom-present"
            carList.add(
                CarModel(
                    make = makeVal,
                    model = modelVal,
                    year = year ?: yearFrom,
                    fuel_type = null,
                    transmission = null,
                    trimId = currentGen.optInt("id"),
                    trimName = "$genName ($years)"
                )
            )
        }
        return@withContext carList
    }

    suspend fun searchByVin(vin: String, apiKey: String): List<CarModel> = withContext(Dispatchers.IO) {
        val cleanVin = vin.trim()
        val urlString = "https://vpic.nhtsa.dot.gov/api/vehicles/decodevinvalues/$cleanVin?format=json"

        val request = Request.Builder()
            .url(urlString)
            .get()
            .build()

        try {
            val response: Response = okHttpClient.newCall(request).execute()
            val responseBody = response.body?.string()

            if (response.isSuccessful && !responseBody.isNullOrEmpty()) {
                val jsonObject = JSONObject(responseBody)
                val resultsArray = jsonObject.optJSONArray("Results")

                if (resultsArray != null && resultsArray.length() > 0) {
                    val carData = resultsArray.getJSONObject(0)

                    val makeVal = carData.optString("Make", "").trim()
                    val modelVal = carData.optString("Model", "").trim()
                    val yearStr = carData.optString("ModelYear", "").trim()
                    val yearVal = yearStr.toIntOrNull() ?: 2020

                    val rawFuel = carData.optString("FuelTypePrimary", "").trim()
                    val rawTrans = carData.optString("TransmissionStyle", "").trim()

                    val fuelType = if (rawFuel.isNotEmpty() && !rawFuel.equals("Not Applicable", ignoreCase = true)) rawFuel else "Gasoline"
                    val transmission = if (rawTrans.isNotEmpty() && !rawTrans.equals("Not Applicable", ignoreCase = true)) rawTrans else "Automatic"

                    if (makeVal.isNotEmpty() && modelVal.isNotEmpty() && !makeVal.equals("Not Applicable", ignoreCase = true)) {
                        val car = CarModel(
                            make = makeVal,
                            model = modelVal,
                            year = yearVal,
                            fuel_type = fuelType,
                            transmission = transmission
                        )
                        return@withContext listOf(car)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return@withContext emptyList()
    }
}