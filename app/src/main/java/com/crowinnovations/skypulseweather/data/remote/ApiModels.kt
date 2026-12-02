package com.crowinnovations.skypulseweather.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class OpenMeteoForecastResponse(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val timezone: String = "UTC",
    val current: OpenMeteoCurrentDto? = null,
    val hourly: OpenMeteoHourlyDto? = null,
    val daily: OpenMeteoDailyDto? = null
)

@Serializable
data class OpenMeteoCurrentDto(
    val time: String = "",
    @SerialName("temperature_2m") val temperature2m: Double = 0.0,
    @SerialName("apparent_temperature") val apparentTemperature: Double = 0.0,
    @SerialName("is_day") val isDay: Int = 1,
    val precipitation: Double = 0.0,
    @SerialName("weather_code") val weatherCode: Int = 0,
    @SerialName("cloud_cover") val cloudCover: Int = -1,
    @SerialName("cloud_cover_low") val cloudCoverLow: Int = -1,
    @SerialName("cloud_cover_mid") val cloudCoverMid: Int = -1,
    @SerialName("cloud_cover_high") val cloudCoverHigh: Int = -1,
    @SerialName("direct_radiation") val directRadiation: Double = -1.0,
    @SerialName("shortwave_radiation") val shortwaveRadiation: Double = -1.0,
    @SerialName("diffuse_radiation") val diffuseRadiation: Double = -1.0,
    @SerialName("wind_speed_10m") val windSpeed10m: Double = -1.0,
    @SerialName("relative_humidity_2m") val relativeHumidity2m: Int = 0,
    @SerialName("uv_index") val uvIndex: Double = -1.0
)

@Serializable
data class OpenMeteoHourlyDto(
    val time: List<String> = emptyList(),
    @SerialName("temperature_2m") val temperature2m: List<Double?> = emptyList(),
    @SerialName("precipitation_probability") val precipitationProbability: List<Int?> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
    @SerialName("cloud_cover") val cloudCover: List<Int?> = emptyList(),
    @SerialName("cloud_cover_low") val cloudCoverLow: List<Int?> = emptyList(),
    @SerialName("cloud_cover_mid") val cloudCoverMid: List<Int?> = emptyList(),
    @SerialName("cloud_cover_high") val cloudCoverHigh: List<Int?> = emptyList(),
    @SerialName("direct_radiation") val directRadiation: List<Double?> = emptyList(),
    @SerialName("shortwave_radiation") val shortwaveRadiation: List<Double?> = emptyList(),
    @SerialName("diffuse_radiation") val diffuseRadiation: List<Double?> = emptyList(),
    @SerialName("is_day") val isDay: List<Int?> = emptyList()
)

@Serializable
data class OpenMeteoDailyDto(
    val time: List<String> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
    @SerialName("temperature_2m_max") val temperatureMax: List<Double?> = emptyList(),
    @SerialName("temperature_2m_min") val temperatureMin: List<Double?> = emptyList(),
    @SerialName("precipitation_probability_max") val precipitationProbabilityMax: List<Int?> = emptyList(),
    val sunrise: List<String?> = emptyList(),
    val sunset: List<String?> = emptyList()
)

@Serializable
data class OpenMeteoGeocodingResponse(
    val results: List<OpenMeteoGeoResultDto>? = null
)

@Serializable
data class OpenMeteoGeoResultDto(
    val id: Long = 0L,
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    @SerialName("country_code") val countryCode: String? = null,
    val country: String? = null,
    val admin1: String? = null,
    val admin2: String? = null,
    val postcodes: List<String>? = null
)

@Serializable
data class ZippopotamResponse(
    @SerialName("post code") val postCode: String = "",
    val country: String = "",
    @SerialName("country abbreviation") val countryAbbreviation: String = "US",
    val places: List<ZippopotamPlaceDto> = emptyList()
)

@Serializable
data class ZippopotamPlaceDto(
    @SerialName("place name") val placeName: String = "",
    val longitude: String = "0.0",
    val state: String = "",
    @SerialName("state abbreviation") val stateAbbreviation: String = "",
    val latitude: String = "0.0"
)

@Serializable
data class NwsAlertsResponse(
    val features: List<NwsAlertFeatureDto> = emptyList()
)

@Serializable
data class NwsAlertFeatureDto(
    val id: String = "",
    val properties: NwsAlertPropertiesDto? = null
)

@Serializable
data class NwsAlertPropertiesDto(
    val id: String? = null,
    val event: String? = null,
    val severity: String? = null,
    val headline: String? = null,
    val description: String? = null,
    val instruction: String? = null,
    val expires: String? = null
)

@Serializable
data class NwsPointsResponse(
    val properties: NwsPointsPropertiesDto? = null
)

@Serializable
data class NwsPointsPropertiesDto(
    val forecast: String? = null,
    val forecastHourly: String? = null,
    val timeZone: String? = null,
    val relativeLocation: NwsRelativeLocationDto? = null
)

@Serializable
data class NwsForecastResponse(
    val properties: NwsForecastPropertiesDto? = null
)

@Serializable
data class NwsForecastPropertiesDto(
    val periods: List<NwsForecastPeriodDto> = emptyList()
)

@Serializable
data class NwsForecastPeriodDto(
    val startTime: String = "",
    val endTime: String = "",
    val isDaytime: Boolean = true,
    val temperature: Double? = null,
    val temperatureUnit: String? = null,
    val probabilityOfPrecipitation: NwsQuantitativeValueDto? = null,
    val relativeHumidity: NwsQuantitativeValueDto? = null,
    val windSpeed: String? = null,
    val icon: String? = null,
    val shortForecast: String? = null
)

@Serializable
data class NwsQuantitativeValueDto(
    val value: Double? = null
)

@Serializable
data class NwsRelativeLocationDto(
    val properties: NwsRelativeLocationPropsDto? = null
)

@Serializable
data class NwsRelativeLocationPropsDto(
    val city: String? = null,
    val state: String? = null
)

@Serializable
data class MetNoForecastResponse(
    val properties: MetNoPropertiesDto? = null
)

@Serializable
data class MetNoPropertiesDto(
    val timeseries: List<MetNoTimeseriesDto> = emptyList()
)

@Serializable
data class MetNoTimeseriesDto(
    val time: String = "",
    val data: MetNoDataDto? = null
)

@Serializable
data class MetNoDataDto(
    val instant: MetNoInstantDto? = null,
    @SerialName("next_1_hours") val next1Hours: MetNoPeriodDto? = null,
    @SerialName("next_6_hours") val next6Hours: MetNoPeriodDto? = null,
    @SerialName("next_12_hours") val next12Hours: MetNoPeriodDto? = null
)

@Serializable
data class MetNoInstantDto(
    val details: MetNoInstantDetailsDto? = null
)

@Serializable
data class MetNoInstantDetailsDto(
    @SerialName("air_temperature") val airTemperature: Double? = null,
    @SerialName("apparent_air_temperature") val apparentAirTemperature: Double? = null,
    @SerialName("cloud_area_fraction") val cloudAreaFraction: Double? = null,
    @SerialName("cloud_area_fraction_low") val cloudAreaFractionLow: Double? = null,
    @SerialName("cloud_area_fraction_medium") val cloudAreaFractionMedium: Double? = null,
    @SerialName("cloud_area_fraction_high") val cloudAreaFractionHigh: Double? = null,
    @SerialName("fog_area_fraction") val fogAreaFraction: Double? = null,
    @SerialName("relative_humidity") val relativeHumidity: Double? = null,
    @SerialName("ultraviolet_index_clear_sky") val uvIndexClearSky: Double? = null,
    @SerialName("wind_speed") val windSpeedMs: Double? = null
)

@Serializable
data class MetNoPeriodDto(
    val summary: MetNoSummaryDto? = null,
    val details: MetNoPeriodDetailsDto? = null
)

@Serializable
data class MetNoSummaryDto(
    @SerialName("symbol_code") val symbolCode: String? = null
)

@Serializable
data class MetNoPeriodDetailsDto(
    @SerialName("air_temperature_max") val airTemperatureMax: Double? = null,
    @SerialName("air_temperature_min") val airTemperatureMin: Double? = null,
    @SerialName("precipitation_amount") val precipitationAmount: Double? = null,
    @SerialName("probability_of_precipitation") val probabilityOfPrecipitation: Double? = null
)
