package app.shelflife.data.meals

import app.shelflife.data.db.Units
import kotlinx.serialization.Serializable

/** How a food counts toward 5 A Day (NHS rules, see [FiveADay]). */
@Serializable
enum class FiveADayKind {
    /** Fresh, frozen or tinned fruit and veg (incl. sweet potato, parsnip, swede, turnip): 80 g a portion. */
    FRUIT_VEG,
    /** Dried fruit: 30 g a portion. */
    DRIED,
    /** 100% juice or smoothie: 150 ml a portion, at most 1 portion a day in total. */
    JUICE,
    /** Beans, lentils, chickpeas (not green beans): 80 g a portion, at most 1 portion a day in total. */
    PULSES,
    /** A product or dish that contains some fruit/veg (pasta sauce, soup): use the estimated portions. */
    MIXED,
    /** Doesn't count: potatoes, yams, cassava, plantain, and everything that isn't fruit or veg. */
    NONE,
}

/** "4.5", "5": portions rounded to halves. */
fun formatPortions(p: Double): String {
    val half = Math.round(p * 2) / 2.0
    return if (half == Math.floor(half)) half.toLong().toString() else half.toString()
}

/** One item's contribution, before the daily caps. */
data class FiveADayPart(val kind: FiveADayKind, val portions: Double)

/**
 * The NHS 5 A Day rules (nhs.uk "5 A Day: what counts?" and "portion sizes"), used to count portions
 * and passed to Gemini whenever it plans or estimates food.
 */
object FiveADay {
    const val TARGET = 5

    /** What Gemini is told; keep in step with [portions] and [dayTotal]. */
    val RULES = """
        |5 A Day (NHS rules), which always applies on top of my own rules: at least 5 portions of fruit and vegetables a day.
        |- 1 portion = 80 g of fresh, frozen or tinned fruit or vegetables (tinned in water or natural juice, no added sugar or salt).
        |  Examples: 1 apple, banana, pear or orange; 2 plums, 2 kiwis or 7 strawberries; 3 heaped tablespoons of cooked
        |  vegetables; 2 broccoli spears; a 5 cm piece of cucumber; 1 medium tomato or 7 cherry tomatoes; 2 handfuls of frozen berries.
        |- Dried fruit: 30 g is 1 portion (eat it with meals, not as a snack between meals).
        |- Juice and smoothies: 150 ml is 1 portion, and they never count as more than 1 portion a day in total.
        |- Beans and pulses (lentils, chickpeas, kidney, soy, butter beans; not green beans): 80 g is 1 portion, and they
        |  never count as more than 1 portion a day, however much you eat.
        |- Potatoes, yams, cassava and plantain do NOT count (they're starchy food). Sweet potatoes, parsnips, swedes and turnips do.
        |- Fruit and vegetables cooked into dishes (soups, stews, pasta sauces) count, by the amount of fruit/veg in them.
    """.trimMargin()

    /** Grams (or ml) of one portion for kinds that are counted by weight. */
    private fun portionSize(kind: FiveADayKind): Pair<Double, String>? = when (kind) {
        FiveADayKind.FRUIT_VEG, FiveADayKind.PULSES -> 80.0 to "g"
        FiveADayKind.DRIED -> 30.0 to "g"
        FiveADayKind.JUICE -> 150.0 to "ml"
        FiveADayKind.MIXED, FiveADayKind.NONE -> null
    }

    /**
     * Portions in [quantity] [unit] of a food of [kind]. Weights and volumes are counted exactly;
     * for pieces, packs or mixed dishes, [estimate] (from Gemini) is used.
     */
    fun portions(kind: FiveADayKind, quantity: Double, unit: String, estimate: Double): Double {
        if (kind == FiveADayKind.NONE) return 0.0
        val (size, sizeUnit) = portionSize(kind) ?: return estimate.coerceAtLeast(0.0)
        val amount = Units.convert(quantity, unit, sizeUnit) ?: return estimate.coerceAtLeast(0.0)
        return amount / size
    }

    /** A day's (or meal's) portions, with juice and pulses capped at 1 portion each. */
    fun dayTotal(parts: List<FiveADayPart>): Double {
        fun sum(kind: FiveADayKind) = parts.filter { it.kind == kind }.sumOf { it.portions }
        return sum(FiveADayKind.FRUIT_VEG) + sum(FiveADayKind.DRIED) + sum(FiveADayKind.MIXED) +
            minOf(1.0, sum(FiveADayKind.JUICE)) + minOf(1.0, sum(FiveADayKind.PULSES))
    }
}
