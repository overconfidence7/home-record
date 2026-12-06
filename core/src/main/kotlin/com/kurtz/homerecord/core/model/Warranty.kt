package com.kurtz.homerecord.core.model

/**
 * An item's warranty as the item page shows it (AC-H7, AC-C34): parts and labor terms, the summary, where and when it
 * was looked up, whether it is registered, and its [stage]. [confidence] is the lookup's level (HIGH, MEDIUM, LOW,
 * MANUAL) with any review prefix removed. Sync keys and the special-terms JSON stay on the entity.
 */
data class Warranty(
    val id: String,
    val itemId: String,
    val partsMonths: Int? = null,
    val laborMonths: Int? = null,
    val endsOn: String? = null,
    val registrationRequired: Boolean = false,
    val registered: Boolean = false,
    val registrationUrl: String? = null,
    val sourceUrl: String? = null,
    val lookedUpAt: Long? = null,
    val confidence: String = MANUAL,
    val summary: String? = null,
    val stage: WarrantyStage = WarrantyStage.Confirmed,
) {
    companion object {
        /** Stored confidence of a lookup queued while offline. */
        const val PENDING = "PENDING"
        /** Stored confidence prefix of fetched terms waiting for the user's review. */
        const val REVIEW_PREFIX = "REVIEW_"
        const val MANUAL = "MANUAL"

        /** The stage a stored confidence value stands for. */
        fun stageOf(confidence: String): WarrantyStage = when {
            confidence == PENDING -> WarrantyStage.Queued
            confidence.startsWith(REVIEW_PREFIX) -> WarrantyStage.AwaitingReview
            else -> WarrantyStage.Confirmed
        }
    }
}

/** Where a warranty stands: the terms are confirmed, a lookup is queued offline, or found terms wait for review. */
enum class WarrantyStage { Confirmed, Queued, AwaitingReview }
