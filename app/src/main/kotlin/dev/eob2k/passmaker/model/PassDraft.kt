package dev.eob2k.passmaker.model

import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** The five PKPASS styles; [key] is the object that holds the fields in `pass.json`. */
enum class PassStyle(val key: String, val label: String) {
    Generic("generic", "Generic"),
    StoreCard("storeCard", "Store card"),
    EventTicket("eventTicket", "Event ticket"),
    BoardingPass("boardingPass", "Boarding pass"),
    Coupon("coupon", "Coupon"),
}

enum class Transit(val key: String, val label: String) {
    Air("PKTransitTypeAir", "Flight"),
    Train("PKTransitTypeTrain", "Train"),
    Bus("PKTransitTypeBus", "Bus"),
    Boat("PKTransitTypeBoat", "Boat"),
    Generic("PKTransitTypeGeneric", "Other"),
}

/** [key] is null for a type that no pass can hold, which is drawn as a picture instead. */
enum class CodeFormat(val key: String?, val label: String) {
    Qr("PKBarcodeFormatQR", "QR"),
    Aztec("PKBarcodeFormatAztec", "Aztec"),
    Pdf417("PKBarcodeFormatPDF417", "PDF417"),
    Code128("PKBarcodeFormatCode128", "Code 128"),
    Ean13(null, "EAN-13"),
    Code39(null, "Code 39"),
    ;

    val isPicture get() = key == null
}

enum class FieldKind(val label: String) {
    Text("Text"),
    Date("Date"),
    Time("Time"),
    DateTime("Date & time"),
    Currency("Money"),
    ;

    val isTemporal get() = this == Date || this == Time || this == DateTime
}

enum class FieldAlign(val key: String?, val label: String) {
    Natural(null, "Auto align"),
    Left("PKTextAlignmentLeft", "Left"),
    Center("PKTextAlignmentCenter", "Centre"),
    Right("PKTextAlignmentRight", "Right"),
}

enum class Section(val key: String, val label: String, val help: String) {
    Header("headerFields", "Header", "Top right, next to the logo"),
    Primary("primaryFields", "Primary", "The big text"),
    Secondary("secondaryFields", "Secondary", "First row of details"),
    Auxiliary("auxiliaryFields", "Auxiliary", "Second row of details"),
    Back("backFields", "Back", "Listed under Details in the wallet"),
}

/** How many fields fit a section: what PassKit and Tutu draw without crowding. */
fun PassStyle.maxFields(section: Section): Int =
    when (section) {
        Section.Header -> 3
        Section.Primary -> if (this == PassStyle.BoardingPass) 2 else 1
        Section.Secondary, Section.Auxiliary -> 4
        Section.Back -> 30
    }

/** More fields than fit. An issuer may crowd its own pass, so an import is only held to the limit once fields are added. */
fun PassDraft.isOverfilled(section: Section): Boolean {
    val filled = section(section).filter { it.isFilled }
    return filled.size > style.maxFields(section) && filled.any { it.source == null }
}

/** A pass image; the box is PassKit's, in points. [crops] images fill their box, the others fit inside it. */
enum class ImageSlot(
    val fileName: String,
    val label: String,
    val help: String,
    val width: Int,
    val height: Int,
    val crops: Boolean = false,
) {
    Logo("logo", "Logo", "Top left. Wide or square both work", 160, 50),
    Icon("icon", "Icon", "Used in lists, and when there is no logo. Made from the logo if left empty", 38, 38, true),
    Strip("strip", "Strip", "Banner behind the big text", 375, 144, true),
    Thumbnail("thumbnail", "Thumbnail", "Picture beside the big text", 90, 90),
    Background("background", "Background", "Blurred behind the whole ticket", 180, 220, true),
    Footer("footer", "Footer", "Thin image above the barcode", 286, 15),
    ;

    /** The slot's height for [style]: PassKit's event ticket strip is shorter. */
    fun heightFor(style: PassStyle) = if (this == Strip && style == PassStyle.EventTicket) 98 else height
}

/** The images a wallet draws for this style. Others are neither offered nor exported. */
val PassStyle.slots: List<ImageSlot>
    get() =
        listOf(ImageSlot.Logo, ImageSlot.Icon) +
            when (this) {
                PassStyle.Generic -> listOf(ImageSlot.Thumbnail)
                PassStyle.StoreCard, PassStyle.Coupon -> listOf(ImageSlot.Strip)
                PassStyle.EventTicket -> listOf(ImageSlot.Strip, ImageSlot.Thumbnail, ImageSlot.Background)
                PassStyle.BoardingPass -> listOf(ImageSlot.Footer)
            }

/**
 * One field. [value] is plain text, a plain decimal for [FieldKind.Currency], or an ISO local date-time for the
 * temporal kinds. [hint] is example text from a template: shown greyed in the preview and never exported.
 */
@Serializable
data class DraftField(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "",
    val value: String = "",
    val hint: String = "",
    val kind: FieldKind = FieldKind.Text,
    val align: FieldAlign = FieldAlign.Natural,
    val currency: String = "GBP",
    val source: FieldSource? = null,
) {
    /** Still as imported, and so written back exactly as it came. */
    val isUntouched get() = source != null && keepsValue && label == source.label && align == source.align

    val keepsValue get() = source != null && value == source.value && kind == source.kind && currency == source.currency

    /** Issuers use blank fields as spacers, so an imported one counts until it is changed. */
    val isFilled get() = value.isNotBlank() || isUntouched
}

/** An imported field: its original [json], and what the editor made of it, to tell whether it has been changed. */
@Serializable
data class FieldSource(
    val json: JsonObject,
    val label: String,
    val value: String,
    val kind: FieldKind,
    val align: FieldAlign,
    val currency: String,
)

/** The parts of an imported pass that the editor has no control for, kept so that exporting does not lose them. */
@Serializable
data class PassSource(
    val carried: JsonObject,
    val style: PassStyle,
    val carriedStyle: JsonObject,
    /** The expiry as the draft had it on import, and as the file wrote it. */
    val expires: String?,
    val expirationDate: String?,
    val code: CodeSource?,
)

/** An imported barcode, with its original [json] keys: issuers may list several, in order of preference. */
@Serializable
data class CodeSource(val format: CodeFormat, val message: String, val altText: String?, val json: JsonObject)

@Serializable
data class PassColours(val background: Int, val foreground: Int, val label: Int)

/** Everything the user edits about one pass. Image values are file names in the pass's own folder. */
@Serializable
data class PassDraft(
    val id: String = UUID.randomUUID().toString(),
    val updatedAt: Long = 0,
    val serial: String = UUID.randomUUID().toString(),
    val style: PassStyle = PassStyle.Generic,
    val transit: Transit = Transit.Air,
    val organisation: String = "",
    val organisationHint: String = "Organisation",
    val logoText: String = "",
    val description: String = "",
    val colours: PassColours = PassColours(0x2E1546, 0xFFFFFF, 0xD9C6F2),
    val fields: Map<Section, List<DraftField>> = emptyMap(),
    val codeFormat: CodeFormat? = CodeFormat.Qr,
    val codeMessage: String = "",
    val showCodeText: Boolean = true,
    val codeText: String = "",
    val expires: String? = null,
    val images: Map<ImageSlot, String> = emptyMap(),
    val logoRemoveBackground: Boolean = false,
    val logoTint: Boolean = false,
    /** From 0, square corners, to 1, as round as the logo's short side allows. */
    val logoRounding: Float = 0f,
    /** Images that came with an imported pass, already shaped for it: not to be trimmed or cropped. */
    val asIs: Set<ImageSlot> = emptySet(),
    val source: PassSource? = null,
) {
    fun section(section: Section): List<DraftField> = fields[section].orEmpty()

    fun withSection(section: Section, list: List<DraftField>) = copy(fields = fields + (section to list))

    /** The name shown in the app's own list and used for the file name. */
    val title: String
        get() =
            section(Section.Primary).firstOrNull { it.kind == FieldKind.Text && it.value.isNotBlank() }?.value
                ?.takeIf { style != PassStyle.BoardingPass }
                ?: organisation.ifBlank { "Untitled pass" }

    /** The code is drawn into the strip, in place of any strip image. */
    val hasStripCode get() = codeFormat?.isPicture == true && ImageSlot.Strip in style.slots

    /** The pass as it is exported: wallets print the primary field over the strip, so it makes way for a code there. */
    fun arranged(): PassDraft {
        if (!hasStripCode) return this
        return withSection(Section.Secondary, section(Section.Primary) + section(Section.Secondary))
            .withSection(Section.Primary, emptyList())
    }

    /** The text under the code, or null for none. A long payload with no caption of its own gets none. */
    val altText: String?
        get() = if (showCodeText) codeText.ifBlank { codeMessage }.takeIf { it.isNotBlank() && (codeText.isNotBlank() || it.length <= 64) } else null
}
