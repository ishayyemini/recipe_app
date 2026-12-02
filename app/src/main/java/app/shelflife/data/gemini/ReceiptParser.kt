package app.shelflife.data.gemini

import app.shelflife.data.db.StorageLocation
import app.shelflife.data.db.Units
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

@Serializable
data class ParsedReceipt(
    val purchaseDate: String? = null,
    val items: List<ParsedItem> = emptyList(),
)

@Serializable
data class ParsedItem(
    val name: String,
    val originalName: String? = null,
    val quantity: Double = 1.0,
    val unit: String = "pcs",
    val location: String = "FRIDGE",
    val shelfLifeDays: Int = 7,
    val packSize: Double = 0.0,
)

/** A receipt line turned into something we can put in the inventory. */
data class ReceiptLine(
    val name: String,
    val originalName: String?,
    val quantity: Double,
    val unit: String,
    val location: StorageLocation,
    val bestBy: LocalDate,
    /** One container's size in [unit] when bought as several identical containers, else null. */
    val packSize: Double?,
)

class ReceiptParser(private val gemini: GeminiClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val schema = Schema.obj(
        "purchaseDate" to Schema.str("Purchase date printed on the receipt as yyyy-MM-dd, or empty if not visible"),
        "items" to Schema.arr(
            Schema.obj(
                "name" to Schema.str("Short, generic English name, e.g. 'Baby spinach', 'Greek yogurt 0%', 'Chicken breast'"),
                "originalName" to Schema.str("The item text exactly as printed on the receipt"),
                "quantity" to Schema.num("Amount bought, in the given unit"),
                "unit" to Schema.str(enum = Units.ALL),
                "location" to Schema.str("Where it is normally stored at home", enum = StorageLocation.entries.map { it.name }),
                "shelfLifeDays" to Schema.int("Typical days from purchase until best-by, for this storage location"),
                "packSize" to Schema.num("Size of ONE container in the same unit as quantity, when bought as identical containers; 0 otherwise"),
            ),
        ),
        optional = setOf("purchaseDate"),
    )

    suspend fun parse(images: List<ByteArray>, today: LocalDate = LocalDate.now()): List<ReceiptLine> {
        val prompt = """
            These photos show one Israeli supermarket receipt (in Hebrew; a long receipt may span several photos, so don't duplicate lines that appear in two photos).
            Today is $today.

            Extract every food or drink item bought. Rules:
            - Skip non-food products, bags, deposits (פיקדון), discounts/promotions (הנחה, מבצע), subtotals and payment lines. If a discount applies to an item, still list the item once.
            - Translate each item to a short, generic English name a person would use at home. Keep useful details like fat % or flavor, drop brand names unless they matter.
            - Weighed produce/meat: use the printed weight (e.g. 0.532 kg -> quantity 0.532, unit kg).
            - Packaged goods with a printed weight or volume (e.g. 4 yogurts of 150 g): give the TOTAL in g/kg/ml/l (quantity 600, unit g) and packSize = one container (150). Keep the pack size out of the name.
            - Other packaged goods: if 2 identical packs were bought, quantity 2 with unit "pack" or "pcs".
            - location: FREEZER for frozen goods, FRIDGE for fresh dairy/meat/fish/most vegetables and fruit that are usually refrigerated, PANTRY for dry/canned goods and produce kept on the counter (bananas, onions, potatoes).
            - shelfLifeDays: realistic typical shelf life from purchase in that location (e.g. leafy greens 4-5, fresh chicken 2, yogurt 14, frozen fruit 180, rice 365).
        """.trimIndent()

        val raw = gemini.generateJson(prompt, schema, images)
        val receipt = runCatching { json.decodeFromString(ParsedReceipt.serializer(), raw) }
            .getOrElse { throw GeminiException("Couldn't understand Gemini's answer. Try again.") }

        // Use the receipt date only if it's plausible; otherwise assume it was bought today.
        val purchased = receipt.purchaseDate
            ?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
            ?.takeIf { !it.isAfter(today) && it.isAfter(today.minusDays(60)) }
            ?: today

        return receipt.items
            .filter { it.name.isNotBlank() }
            .map { item ->
                ReceiptLine(
                    name = item.name.trim(),
                    originalName = item.originalName?.trim()?.ifBlank { null },
                    quantity = item.quantity.takeIf { it > 0 } ?: 1.0,
                    unit = item.unit.takeIf { it in Units.ALL } ?: "pcs",
                    location = StorageLocation.entries.firstOrNull { it.name == item.location }
                        ?: StorageLocation.FRIDGE,
                    bestBy = purchased.plusDays(item.shelfLifeDays.coerceIn(0, 3650).toLong()),
                    packSize = item.packSize.takeIf { it > 0 && it <= item.quantity && Units.canHavePacks(item.unit) },
                )
            }
    }
}
