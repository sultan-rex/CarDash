package com.andrerinas.openheadunit.host

import com.andrerinas.openheadunit.aap.AapNavigationHelper.NavigationSnapshot
import com.andrerinas.openheadunit.aap.NavigationRoadPolicy
import com.andrerinas.openheadunit.aap.protocol.proto.NavigationStatus.NavigationClusterStatus.NavigationStatusEnum
import com.andrerinas.openheadunit.aap.protocol.proto.NavigationStatus.NavigationManeuver.NavigationType
import com.andrerinas.openheadunit.aap.protocol.proto.NavigationStatus.NextTurnDetail

/** The next step of the route the phone is guiding along, for a host app to draw. */
class NextTurn @JvmOverloads constructor(
    @JvmField val kind: Kind,
    /** For the kinds that have a side: true = left. */
    @JvmField val left: Boolean,
    /** Which exit of a roundabout, or 0 when the phone does not say. */
    @JvmField val exit: Int,
    /** Metres to the turn, or -1 when unknown. */
    @JvmField val meters: Int,
    /** The road turned into, or empty. */
    @JvmField val road: String,
    /** Metres and seconds to the end of the route, or -1 when the phone does not say. */
    @JvmField val destinationMeters: Int = -1,
    @JvmField val destinationSeconds: Long = -1
) {
    enum class Kind { UNKNOWN, STRAIGHT, KEEP, SLIGHT, TURN, SHARP, U_TURN, MERGE, ROUNDABOUT, FERRY, DESTINATION }

    companion object {
        /** Null while no route is running or no step has arrived. */
        @Suppress("DEPRECATION") // Older phones send only the NextTurnDetail messages.
        internal fun from(s: NavigationSnapshot): NextTurn? {
            val status = s.clusterStatus?.payload?.status
            if (status == NavigationStatusEnum.INACTIVE || status == NavigationStatusEnum.UNAVAILABLE) return null
            val state = s.navigationState?.payload
            val detail = s.nextTurnDetail?.payload
            val maneuver = state?.stepsList?.firstOrNull()?.takeIf { it.hasManeuver() }?.maneuver
            if (maneuver == null && detail == null) return null
            val meters = s.currentPosition?.payload
                ?.takeIf { it.hasStepDistance() && it.stepDistance.hasDistance() && it.stepDistance.distance.hasMeters() }
                ?.stepDistance?.distance?.meters
                ?: s.nextTurnDistance?.payload?.takeIf { it.hasDistanceMeters() }?.distanceMeters
                ?: -1
            // The last one is the end of the route; any before it are stops on the way.
            val end = s.currentPosition?.payload?.destinationDistancesList?.lastOrNull()
            return NextTurn(
                kind = if (maneuver != null) kind(maneuver.type) else kind(detail!!),
                left = if (maneuver != null) maneuver.type.name.endsWith("LEFT") else detail!!.side == NextTurnDetail.Side.LEFT,
                exit = maneuver?.roundaboutExitNumber ?: detail?.turnNumber ?: 0,
                meters = meters,
                road = NavigationRoadPolicy.maneuverRoad(state, detail).orEmpty(),
                destinationMeters = end?.takeIf { it.hasDistance() && it.distance.hasMeters() }?.distance?.meters ?: -1,
                destinationSeconds = end?.takeIf { it.hasTimeToArrivalSeconds() }?.timeToArrivalSeconds ?: -1
            )
        }

        private fun kind(type: NavigationType): Kind {
            val n = type.name
            return when {
                n.contains("U_TURN") -> Kind.U_TURN
                n.startsWith("ROUNDABOUT") -> Kind.ROUNDABOUT
                n.startsWith("DESTINATION") -> Kind.DESTINATION
                n.startsWith("FERRY") -> Kind.FERRY
                n.startsWith("KEEP") || n.startsWith("FORK") -> Kind.KEEP
                type == NavigationType.MERGE_SIDE_UNSPECIFIED -> Kind.MERGE
                n.startsWith("MERGE") -> Kind.KEEP
                n.contains("SLIGHT") -> Kind.SLIGHT
                n.contains("SHARP") -> Kind.SHARP
                n.contains("NORMAL") -> Kind.TURN
                type == NavigationType.UNKNOWN -> Kind.UNKNOWN
                else -> Kind.STRAIGHT // depart, name change, straight
            }
        }

        private fun kind(d: NextTurnDetail): Kind {
            // Without a side an arrow could point the wrong way, so none is shown.
            val sided = d.side == NextTurnDetail.Side.LEFT || d.side == NextTurnDetail.Side.RIGHT
            return when (d.nextTurn) {
                NextTurnDetail.NextEvent.DEPART, NextTurnDetail.NextEvent.NAME_CHANGE,
                NextTurnDetail.NextEvent.STRAIGHT -> Kind.STRAIGHT
                NextTurnDetail.NextEvent.SLIGHT_TURN, NextTurnDetail.NextEvent.ON_RAMP,
                NextTurnDetail.NextEvent.OFFRAMP -> if (sided) Kind.SLIGHT else Kind.UNKNOWN
                NextTurnDetail.NextEvent.TURN -> if (sided) Kind.TURN else Kind.UNKNOWN
                NextTurnDetail.NextEvent.SHARP_TURN -> if (sided) Kind.SHARP else Kind.UNKNOWN
                NextTurnDetail.NextEvent.U_TURN -> if (sided) Kind.U_TURN else Kind.UNKNOWN
                NextTurnDetail.NextEvent.FORK -> if (sided) Kind.KEEP else Kind.UNKNOWN
                NextTurnDetail.NextEvent.MERGE -> if (sided) Kind.KEEP else Kind.MERGE
                NextTurnDetail.NextEvent.ROUNDABOUT_ENTER, NextTurnDetail.NextEvent.ROUNDABOUT_EXIT,
                NextTurnDetail.NextEvent.ROUNDABOUT_ENTER_AND_EXIT -> Kind.ROUNDABOUT
                NextTurnDetail.NextEvent.FERRY_BOAT, NextTurnDetail.NextEvent.FERRY_TRAIN -> Kind.FERRY
                NextTurnDetail.NextEvent.DESTINATION -> Kind.DESTINATION
                else -> Kind.UNKNOWN
            }
        }
    }
}
