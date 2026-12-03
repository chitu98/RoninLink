package dev.roninlink.protocol

/**
 * Every picture the Ronin's arrow area can show (sweep videos 1 Dec 2026; all other codes are blank). Used by the
 * icon picker for Coach hints and i-menu items.
 */
object Icons {
    data class Icon(val code: Int, val name: String)

    val all: List<Icon> = listOf(
        Icon(0x00, "Turn left"), Icon(0x01, "Sharp left"), Icon(0x02, "Slight left"), Icon(0x03, "Turn right"),
        Icon(0x04, "Sharp right"), Icon(0x05, "Slight right"), Icon(0x06, "U-turn left"), Icon(0x07, "Straight ahead ↑"),
        Icon(0x08, "Destination flag"), Icon(0x09, "Exit right"), Icon(0x0A, "Exit left"), Icon(0x0F, "Fork left"),
        Icon(0x10, "Fork right"), Icon(0x13, "Keep left"), Icon(0x14, "Keep right"), Icon(0x18, "U-turn"),
        Icon(0x22, "Exit left (lanes)"), Icon(0x23, "Exit right (lanes)"), Icon(0x24, "Ferry"), Icon(0x25, "Arch / tunnel"),
        Icon(0x28, "No entry ⊖"), Icon(0x29, "U-turn hook"),
        Icon(0x32, "Roundabout straight"), Icon(0x33, "Roundabout slight right"), Icon(0x34, "Roundabout right"),
        Icon(0x35, "Roundabout sharp right"), Icon(0x36, "Roundabout back ↓"), Icon(0x37, "Roundabout sharp left"),
        Icon(0x38, "Roundabout left"), Icon(0x39, "Roundabout slight left"),
        Icon(0x41, "Curve sharp left"), Icon(0x42, "Curve left"), Icon(0x43, "Curve slight left"), Icon(0x44, "S-bend"),
        Icon(0x45, "Curve slight right"), Icon(0x46, "Curve right"), Icon(0x47, "Curve sharp right"),
        Icon(0x4D, "Merge"), Icon(0x4E, "Café"), Icon(0x4F, "Fast food / drink"), Icon(0x50, "Restaurant"),
        Icon(0x51, "Fuel station"), Icon(0x52, "Right curve (2)"), Icon(0x53, "Right (2)"), Icon(0x54, "Slight right (2)"),
        Icon(0x55, "S-bend (2)"), Icon(0x56, "Hook left"), Icon(0x57, "Back-left"), Icon(0x58, "Sharp left loop"),
    )

    fun name(code: Int?): String = when (code) {
        null -> "none"
        TurnCodes.BLANK -> "Blank"
        else -> all.firstOrNull { it.code == code }?.name ?: "code %02X".format(code)
    }
}
