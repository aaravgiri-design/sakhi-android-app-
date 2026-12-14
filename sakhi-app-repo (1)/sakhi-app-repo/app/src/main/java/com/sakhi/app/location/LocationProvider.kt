package com.sakhi.app.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.sakhi.app.ring.RingProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * One-shot location for the SOS message.
 *
 * Tries for a single fresh fine-location fix for up to 15 seconds. If no fix
 * arrives in that window it falls back to the last known location and marks it
 * as older, exactly as the spec requires. No background location is requested.
 */
class LocationProvider(context: Context) {

    data class Outcome(
        val fix: LocationFix?,
        /** True when this is a last known fix rather than a fresh one. */
        val usedLastKnown: Boolean,
        /** Short explanation shown in the UI. */
        val note: String,
        val permissionDenied: Boolean = false,
    )

    private val appContext = context.applicationContext

    fun hasFineLocationPermission(): Boolean = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    /** Approximate location is enough for a usable fix; its accuracy is reported as-is. */
    fun hasLocationPermission(): Boolean = hasFineLocationPermission() ||
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    suspend fun requestFix(): Outcome = withContext(Dispatchers.Main) {
        if (!hasLocationPermission()) {
            return@withContext Outcome(
                fix = null,
                usedLastKnown = false,
                note = "Location permission is not granted, so no location can be attached.",
                permissionDenied = true,
            )
        }
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext Outcome(null, false, "Location service is unavailable on this phone.")

        val deadline = SystemClock.elapsedRealtime() + RingProtocol.FRESH_LOCATION_TIMEOUT_MS
        val fineGranted = hasFineLocationPermission()
        val providers = buildList {
            // GPS needs fine location; the network provider also works with approximate.
            if (fineGranted && safeIsEnabled(manager, LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (safeIsEnabled(manager, LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }

        for (provider in providers) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            val location = try {
                waitForFreshFix(manager, provider, remaining)
            } catch (security: SecurityException) {
                null
            } catch (invalid: IllegalArgumentException) {
                null
            }
            if (location != null) {
                return@withContext Outcome(
                    fix = location.toFix(isFresh = true),
                    usedLastKnown = false,
                    note = "Fresh $provider fix.",
                )
            }
        }

        val lastKnown = bestLastKnown(manager)
        if (lastKnown != null) {
            Outcome(
                fix = lastKnown.toFix(isFresh = false),
                usedLastKnown = true,
                note = "No fresh fix within 15 s. Using a last known location instead.",
            )
        } else {
            Outcome(
                fix = null,
                usedLastKnown = false,
                note = "No location available. Turn on GPS, then try again.",
            )
        }
    }

    private fun safeIsEnabled(manager: LocationManager, provider: String): Boolean = try {
        manager.isProviderEnabled(provider)
    } catch (invalid: IllegalArgumentException) {
        false
    } catch (security: SecurityException) {
        false
    }

    private suspend fun waitForFreshFix(
        manager: LocationManager,
        provider: String,
        timeoutMs: Long,
    ): Location? = withTimeoutOrNull(timeoutMs) {
        if (!hasLocationPermission()) return@withTimeoutOrNull null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    manager.getCurrentLocation(provider, signal, appContext.mainExecutor) { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                } catch (security: SecurityException) {
                    // Permission revoked between the check and the request.
                    if (continuation.isActive) continuation.resume(null)
                } catch (invalid: IllegalArgumentException) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        } else {
            suspendCancellableCoroutine<Location?> { continuation ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (continuation.isActive) continuation.resume(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

                    override fun onProviderEnabled(provider: String) = Unit

                    override fun onProviderDisabled(provider: String) = Unit
                }
                try {
                    manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                } catch (security: SecurityException) {
                    continuation.resume(null)
                    return@suspendCancellableCoroutine
                } catch (invalid: IllegalArgumentException) {
                    continuation.resume(null)
                    return@suspendCancellableCoroutine
                }
                continuation.invokeOnCancellation {
                    try {
                        manager.removeUpdates(listener)
                    } catch (security: SecurityException) {
                        // Permission revoked mid-request; nothing else to clean up.
                    }
                }
            }
        }
    }

    private fun bestLastKnown(manager: LocationManager): Location? {
        val candidates = listOfNotNull(
            safeLastKnown(manager, LocationManager.GPS_PROVIDER),
            safeLastKnown(manager, LocationManager.NETWORK_PROVIDER),
            safeLastKnown(manager, LocationManager.PASSIVE_PROVIDER),
        ).filter { it.time > 0L }
        return candidates.sortedWith(
            compareByDescending<Location> { it.time }.thenBy { it.accuracy },
        ).firstOrNull()
    }

    private fun safeLastKnown(manager: LocationManager, provider: String): Location? = try {
        manager.getLastKnownLocation(provider)
    } catch (security: SecurityException) {
        null
    } catch (invalid: IllegalArgumentException) {
        null
    }

    private fun Location.toFix(isFresh: Boolean) = LocationFix(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracy,
        timeMillis = time.takeIf { it > 0L } ?: System.currentTimeMillis(),
        isFresh = isFresh,
        provider = provider,
    )
}
