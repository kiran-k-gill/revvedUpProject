package com.example.revvedup

data class CarModel(
    val make: String,
    val model: String,
    val year: Int,
    val fuel_type: String?,
    val transmission: String?,
    val trimId: Int = 0,
    val trimName: String = ""

)

data class VinResponse(
    val make: String,
    val model: String,
    val year: Int
)