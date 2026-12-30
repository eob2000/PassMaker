package io.github.eob2000.passmaker.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Loyalty
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.Train
import androidx.compose.ui.graphics.vector.ImageVector

class Template(
    val name: String,
    val summary: String,
    val icon: ImageVector,
    private val draft: PassDraft,
) {
    val colours get() = draft.colours

    /** A fresh pass with ids of its own. */
    fun create(): PassDraft {
        val new = PassDraft()
        return draft.copy(
            id = new.id,
            serial = new.serial,
            fields = draft.fields.mapValues { (_, list) -> list.map { it.copy(id = DraftField().id) } },
        )
    }
}

private fun field(label: String, hint: String, kind: FieldKind = FieldKind.Text) =
    DraftField(label = label, hint = hint, kind = kind)

private fun fields(
    header: List<DraftField> = emptyList(),
    primary: List<DraftField> = emptyList(),
    secondary: List<DraftField> = emptyList(),
    auxiliary: List<DraftField> = emptyList(),
    back: List<DraftField> = emptyList(),
) = mapOf(
    Section.Header to header,
    Section.Primary to primary,
    Section.Secondary to secondary,
    Section.Auxiliary to auxiliary,
    Section.Back to back,
)

val TEMPLATES: List<Template> = listOf(
    Template(
        "Loyalty card", "Points and rewards cards", Icons.Outlined.Loyalty,
        PassDraft(
            style = PassStyle.StoreCard,
            organisationHint = "Shop name",
            colours = PassColours(0x210B38, 0xE9DAFB, 0xFFFFFF),
            fields = fields(
                primary = listOf(field("", "Rewards Card")),
                secondary = listOf(field("Name", "Alex Smith"), field("Member no.", "1234 5678")),
            ),
        ),
    ),
    Template(
        "Membership", "Gym, library, club or ID", Icons.Outlined.Badge,
        PassDraft(
            style = PassStyle.Generic,
            organisationHint = "Club name",
            colours = PassColours(0x0B3B36, 0xFFFFFF, 0x9FE0D0),
            fields = fields(
                primary = listOf(field("Member", "Alex Smith")),
                secondary = listOf(field("Member no.", "00012345"), field("Valid until", "31 Dec 2027", FieldKind.Date)),
            ),
        ),
    ),
    Template(
        "Cinema ticket", "Film, screen and seats", Icons.Outlined.Theaters,
        PassDraft(
            style = PassStyle.EventTicket,
            organisationHint = "Cinema",
            colours = PassColours(0x1B1B1F, 0xFFFFFF, 0xF2B84B),
            fields = fields(
                header = listOf(field("Screen", "4")),
                primary = listOf(field("Film", "Film title")),
                secondary = listOf(field("Date", "12 Jun 2027", FieldKind.Date), field("Time", "19:30", FieldKind.Time)),
                auxiliary = listOf(field("Seats", "F7, F8"), field("Ticket", "2 x Adult")),
                back = listOf(field("Booking reference", "ABC123")),
            ),
        ),
    ),
    Template(
        "Event ticket", "Concerts, sport and festivals", Icons.Outlined.ConfirmationNumber,
        PassDraft(
            style = PassStyle.EventTicket,
            organisationHint = "Promoter or venue",
            colours = PassColours(0x5A1030, 0xFFFFFF, 0xFFB3C7),
            fields = fields(
                header = listOf(field("Date", "12 Jun 2027", FieldKind.Date)),
                primary = listOf(field("Event", "Event name")),
                secondary = listOf(field("Venue", "City Arena"), field("Doors", "18:30", FieldKind.Time)),
                auxiliary = listOf(field("Section", "B"), field("Row", "12"), field("Seat", "34")),
                back = listOf(field("Booking reference", "ABC123")),
            ),
        ),
    ),
    Template(
        "Flight", "Boarding pass", Icons.Outlined.Flight,
        PassDraft(
            style = PassStyle.BoardingPass,
            transit = Transit.Air,
            organisationHint = "Airline",
            colours = PassColours(0x0B2A5B, 0xFFFFFF, 0x9CC4FF),
            codeFormat = CodeFormat.Aztec,
            showCodeText = false,
            fields = fields(
                header = listOf(field("Flight", "AB 123"), field("Gate", "22")),
                primary = listOf(field("London", "LHR"), field("New York", "JFK")),
                secondary = listOf(field("Passenger", "Alex Smith"), field("Date", "12 Jun 2027", FieldKind.Date)),
                auxiliary = listOf(field("Boards", "09:40", FieldKind.Time), field("Seat", "14A"), field("Group", "2")),
                back = listOf(field("Booking reference", "ABC123")),
            ),
        ),
    ),
    Template(
        "Train ticket", "Rail, with coach and seat", Icons.Outlined.Train,
        PassDraft(
            style = PassStyle.BoardingPass,
            transit = Transit.Train,
            organisationHint = "Train company",
            colours = PassColours(0xF4F1EA, 0x1D1D1B, 0xB3400F),
            codeFormat = CodeFormat.Aztec,
            showCodeText = false,
            fields = fields(
                header = listOf(field("Date", "12 Jun 2027", FieldKind.Date)),
                primary = listOf(field("From", "Leeds"), field("To", "York")),
                secondary = listOf(field("Departs", "10:15", FieldKind.Time), field("Coach", "C"), field("Seat", "21")),
                auxiliary = listOf(field("Ticket", "Off-Peak Return"), field("Railcard", "None")),
                back = listOf(field("Ticket number", "ABC123")),
            ),
        ),
    ),
    Template(
        "Coupon", "Offers and discounts", Icons.Outlined.LocalOffer,
        PassDraft(
            style = PassStyle.Coupon,
            organisationHint = "Shop name",
            colours = PassColours(0xC62828, 0xFFFFFF, 0xFFE0B2),
            codeFormat = CodeFormat.Code128,
            fields = fields(
                primary = listOf(field("In store and online", "20% off")),
                secondary = listOf(field("Expires", "31 Dec 2027", FieldKind.Date)),
                back = listOf(field("Terms", "One use per customer")),
            ),
        ),
    ),
    Template(
        "Gift card", "Balance and card number", Icons.Outlined.CardGiftcard,
        PassDraft(
            style = PassStyle.StoreCard,
            organisationHint = "Shop name",
            colours = PassColours(0x14532D, 0xFFFFFF, 0xBBF7D0),
            codeFormat = CodeFormat.Code128,
            fields = fields(
                primary = listOf(field("Balance", "£25.00", FieldKind.Currency)),
                secondary = listOf(field("Card number", "6335 0000 0000")),
                back = listOf(field("PIN", "0000")),
            ),
        ),
    ),
    Template(
        "Blank", "Start from nothing", Icons.AutoMirrored.Outlined.NoteAdd,
        PassDraft(
            colours = PassColours(0x26282E, 0xFFFFFF, 0xB8BCC8),
            fields = fields(primary = listOf(field("", "Title"))),
        ),
    ),
)
