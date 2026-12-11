package com.duoplay.app.domain.engine

/**
 * Treat catalogue: real-world treats one partner can request from the other,
 * paid for with hearts. Pure logic, no Android classes.
 */
object TreatCatalog {
    data class TreatDef(
        val id: String,
        val name: String,
        val description: String,
        val cost: Int,
    )

    val TREATS: List<TreatDef> = listOf(
        TreatDef("coffee_treat", "Coffee Treat", "Your partner makes or buys you a coffee.", 50),
        TreatDef("dessert_treat", "Dessert Treat", "A dessert of your choice, on your partner.", 60),
        TreatDef("movie_night", "Movie Night", "Pick the film, partner brings the snacks.", 100),
        TreatDef("favourite_meal", "Favourite Meal", "Your favourite meal, cooked or ordered by your partner.", 120),
        TreatDef("relax_treat", "Relax Treat", "An evening off chores, with a foot rub or a quiet hour.", 150),
        TreatDef("surprise_date", "Surprise Date", "Your partner plans a surprise date for you.", 200),
    )

    fun treatById(id: String): TreatDef? = TREATS.firstOrNull { it.id == id }

    /** A custom treat needs a non-blank name and a cost between 30 and 300 hearts. */
    fun validateCustom(name: String, cost: Int): Boolean =
        name.isNotBlank() && cost in 30..300

    /** True when [balance] covers the treat [cost]. */
    fun canRequest(balance: Int, cost: Int): Boolean = balance >= cost
}
