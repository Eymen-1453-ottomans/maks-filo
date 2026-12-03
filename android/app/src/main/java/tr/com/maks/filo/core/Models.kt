// MAKS Filo – sunucu modelleri (iOS Shared/Core.swift ile birebir)
package tr.com.maks.filo.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable data class LoginResponse(val token: String, val user: User)
@Serializable data class UserStats(val pickups: Int? = null, val returns: Int? = null, val issuesReported: Int? = null, val totalKm: Double? = null)
@Serializable data class Eligibility(val ok: Boolean = true, val reason: String? = null, val banReason: String? = null, val until: String? = null)
@Serializable data class RatingStats(val avg: Double? = null, val count: Int? = null, val last: Int? = null)
@Serializable data class Decision(val status: String? = null)
@Serializable data class Notice(val id: String, val type: String, val ts: String? = null, val date: String? = null, val start: String? = null,
                                val warnings: Int? = null, val until: String? = null, val score: Int? = null, val plate: String? = null, val note: String? = null)
@Serializable data class StaffStatus(val eligibility: Eligibility = Eligibility(), val warnings: Int? = null, val rating: RatingStats? = null,
                                     val banUntil: String? = null, val banReason: String? = null, val decision: Decision? = null, val notices: List<Notice>? = null)
@Serializable data class Incident(val id: String, val type: String, val date: String? = null, val description: String? = null, val addedBy: String? = null)
@Serializable data class WarningEntry(val ts: String? = null, val date: String? = null, val start: String? = null)
@Serializable data class User(
    val id: String, val role: String? = null, val tc: String? = null, val username: String? = null, val name: String = "",
    val phone: String? = null, val email: String? = null, val department: String? = null, val onboarded: Boolean? = null, val active: Boolean? = null,
    val createdAt: String? = null, val lastLogin: String? = null, val currentVehicle: String? = null, val stats: UserStats? = null,
    val status: StaffStatus? = null, val incidents: List<Incident>? = null, val requiresApproval: Boolean? = null, val warningLog: List<WarningEntry>? = null,
    val phoneVerified: Boolean? = null, val emailVerified: Boolean? = null, val cardCode: String? = null, val deleted: Boolean? = null,
) { val isVerified: Boolean get() = (phoneVerified == true) && (emailVerified == true) }

@Serializable data class Loc(val lat: Double, val lng: Double, val ts: String? = null, val speed: Double? = null)
@Serializable data class PendingRating(val returnHandoverId: String, val userName: String? = null, val returnedAt: String? = null, val km: Double? = null, val fuel: Double? = null)
@Serializable data class Driver(val id: String, val name: String, val phone: String? = null, val email: String? = null, val department: String? = null, val tc: String? = null)
@Serializable data class AssignmentMini(val id: String, val startedAt: String? = null, val startKm: Double? = null)
@Serializable data class Installment(val period: String, val year: Int, val no: Int, val due: String, val started: Boolean, val paid: Boolean, val paidAt: String? = null, val days: Int? = null)
@Serializable data class MTV(val amount: Double? = null, val installments: List<Installment>? = null, val status: String? = null, val days: Int? = null)
@Serializable data class VehicleIssue(val id: String, val kind: String? = null, val items: List<String>? = null, val notes: String? = null, val userName: String? = null,
                                      val ts: String? = null, val resolved: Boolean? = null, val resolvedBy: String? = null, val resolvedAt: String? = null)
@Serializable data class PlannedRoute(val destName: String? = null, val destLat: Double? = null, val destLng: Double? = null, val coords: List<List<Double>>? = null,
                                      val distanceKm: Double? = null, val durationMin: Double? = null, val ts: String? = null)
@Serializable data class Vehicle(
    val id: String, val plate: String, val brand: String = "", val model: String = "",
    val year: Int? = null, val fuelType: String? = null, val km: Double? = null, val fuelLevel: Double? = null, val status: String = "musait",
    val inspectionDate: String? = null, val insuranceDate: String? = null, val inspectionDays: Int? = null, val insuranceDays: Int? = null, val transmission: String? = null,
    val inUseByMe: Boolean? = null, val pendingRating: PendingRating? = null, val pendingRequest: Boolean? = null,
    val lastLocation: Loc? = null, val track: List<List<Double>>? = null, val notes: String? = null,
    val driver: Driver? = null, val assignment: AssignmentMini? = null, val mtv: MTV? = null, val issues: List<VehicleIssue>? = null,
    val gpsKm: Double? = null, val route: PlannedRoute? = null,
)
@Serializable data class Assignment(val id: String, val vehicleId: String? = null, val startedAt: String? = null, val startKm: Double? = null,
                                    val gpsKm: Double? = null, val vehicle: Vehicle? = null)
@Serializable data class MeResponse(val user: User, val activeAssignment: Assignment? = null, val status: StaffStatus? = null)
@Serializable data class HistoryItem(val id: String, val startedAt: String? = null, val endedAt: String? = null, val startKm: Double? = null, val endKm: Double? = null,
                                     val plate: String? = null, val brand: String? = null, val model: String? = null)
@Serializable data class VMini(val plate: String, val brand: String? = null, val model: String? = null, val transmission: String? = null)
@Serializable data class Appointment(
    val id: String, val userId: String? = null, val date: String, val start: String, val end: String,
    val purpose: String? = null, val destination: String? = null, val status: String,
    val vehicle: VMini? = null, val adminNote: String? = null, val userName: String? = null, val department: String? = null, val user: User? = null,
    val decidedBy: String? = null, val decidedAt: String? = null, val createdAt: String? = null,
)
@Serializable data class RatingItem(val id: String, val score: Int, val comment: String? = null, val ts: String? = null, val plate: String? = null,
                                    val fromName: String? = null, val toName: String? = null, val toUserId: String? = null)
@Serializable data class MyRatings(val stats: RatingStats = RatingStats(), val list: List<RatingItem> = emptyList())
@Serializable data class Verify(val method: String, val at: String? = null)
@Serializable data class Media(val id: String, val type: String? = null, val url: String = "", val ts: String? = null, val lat: Double? = null, val lng: Double? = null,
                               val userName: String? = null, val plate: String? = null, val phase: String? = null)
@Serializable data class Handover(
    val id: String, val kind: String, val plate: String? = null, val vehicleName: String? = null, val userName: String? = null, val userPhone: String? = null,
    val startedAt: String? = null, val completedAt: String? = null, val km: Double? = null, val fuel: Double? = null, val issues: List<String>? = null, val mediaCount: Int? = null,
    val gpsKm: Double? = null, val verify: Verify? = null, val checklist: Map<String, Boolean>? = null, val notes: String? = null,
    val media: List<Media>? = null, val user: User? = null, val rating: RatingItem? = null,
)
@Serializable data class VehicleRequest(val id: String, val type: String, val plate: String, val data: Map<String, JsonElement>? = null, val before: Map<String, JsonElement>? = null,
                                        val status: String, val createdAt: String? = null, val userName: String? = null, val department: String? = null, val decidedBy: String? = null, val note: String? = null)
@Serializable data class SOSItem(val id: String, val ts: String? = null, val lat: Double? = null, val lng: Double? = null, val status: String, val userName: String? = null,
                                 val phone: String? = null, val department: String? = null, val tc: String? = null, val plate: String? = null, val handledBy: String? = null)
@Serializable data class PickupRequest(val id: String, val userId: String, val status: String, val createdAt: String? = null, val plate: String? = null,
                                       val vehicleName: String? = null, val user: User? = null, val note: String? = null)
@Serializable data class PwRequest(val id: String, val status: String, val createdAt: String? = null, val note: String? = null, val phone: String? = null,
                                   val userName: String? = null, val tc: String? = null, val userPhone: String? = null, val department: String? = null)
@Serializable data class FeedEvent(val id: String, val type: String, val ts: String? = null, val message: String? = null, val userName: String? = null, val plate: String? = null, val data: JsonElement? = null)
@Serializable data class OutboxItem(val id: String, val channel: String, val to: String? = null, val code: String? = null, val userName: String? = null, val ts: String? = null)
@Serializable data class Overview(
    val vehicles: List<Vehicle> = emptyList(), val events: List<FeedEvent> = emptyList(), val staff: List<User> = emptyList(),
    val appointments: List<Appointment> = emptyList(), val handovers: List<Handover> = emptyList(),
    val vehicleRequests: List<VehicleRequest>? = null, val sos: List<SOSItem>? = null, val ratings: List<RatingItem>? = null,
    val pickupRequests: List<PickupRequest>? = null, val pwRequests: List<PwRequest>? = null,
    val archivedCount: Int? = null, val archiveDays: Int? = null, val simOn: Boolean? = null,
    val outbox: List<OutboxItem>? = null, val aiEnabled: Boolean? = null,
)
@Serializable data class HandoverStart(val id: String? = null, val pendingApproval: Boolean? = null, val requestId: String? = null)
@Serializable data class ReqStatus(val status: String, val note: String? = null)
@Serializable data class LocResp(val gpsKm: Double? = null, val tracking: Boolean? = null)
@Serializable data class SimResp(val on: Boolean = false, val inUse: Int? = null)
@Serializable data class PwResolve(val password: String? = null, val userName: String? = null, val phone: String? = null, val userPhone: String? = null)
@Serializable data class VehicleExtras(val history: List<Handover>? = null, val archivedCount: Int? = null, val allIssues: List<VehicleIssue>? = null)
@Serializable data class AIAnswer(val answer: String, val source: String? = null)
@Serializable data class VerifySend(val cooldown: Int? = null, val remainingToday: Int? = null, val testMode: Boolean? = null, val to: String? = null)
@Serializable data class MyTrack(val track: List<List<Double>>? = null, val route: PlannedRoute? = null, val gpsKm: Double? = null)
@Serializable data class CompleteResp(val tripKm: Double? = null, val km: Double? = null)
@Serializable data class LocEvent(val vehicleId: String, val lat: Double, val lng: Double, val speed: Double? = null, val ts: String? = null, val gpsKm: Double? = null)
@Serializable data class AvailableVehicle(val id: String, val plate: String, val brand: String = "", val model: String = "", val transmission: String? = null, val status: String = "")
@Serializable data class PlateKey(val plate: String, val key: String)
