package com.gatar.recipedealer.recipes

import com.gatar.recipedealer.model.Group
import com.gatar.recipedealer.model.Recipe
import org.junit.Assert.assertEquals
import org.junit.Test

class RecipeDiffTest {
    private fun marked(s: String, ranges: List<IntRange>) = ranges.map { s.substring(it) }

    @Test fun sameLinesAreNotMarked() {
        assertEquals(listOf(emptyList<IntRange>(), emptyList()), RecipeDiff.lines(listOf("2 jajka", "Mąka"), listOf("2  jajka ", "mąka")))
    }

    @Test fun anInsertedLineIsMarkedWholeTheRestStays() {
        val a = listOf("Pokrój cebulę.", "Podsmaż boczek.", "Dodaj kapustę.")
        val marks = RecipeDiff.lines(a, listOf("Pokrój cebulę.", "Dodaj kapustę."))
        assertEquals(listOf(emptyList(), listOf(a[1].indices), emptyList()), marks)
    }

    @Test fun aChangedLineMarksOnlyTheChangedWords() {
        val a = "Gotuj na małym ogniu 40 minut."
        val marks = RecipeDiff.lines(listOf("Pokrój.", a), listOf("Pokrój.", "Gotuj na małym ogniu 30 minut."))
        assertEquals(listOf("40"), marked(a, marks[1]))
    }

    @Test fun neighbouringChangedWordsAreOneRange() {
        val a = "Piecz w 180 stopniach"
        assertEquals(listOf("w 180 stopniach"), marked(a, RecipeDiff.text(a, "Piecz godzinę")))
    }

    @Test fun punctuationAndCaseDoNotCount() {
        assertEquals(emptyList<IntRange>(), RecipeDiff.text("Sól, pieprz.", "sól pieprz"))
    }

    @Test fun marksCoverTitleAndFlattenedGroups() {
        val shown = Recipe(title = "Bigos staropolski",
            ingredientGroups = listOf(Group(items = listOf("kapusta")), Group(name = "Mięso", items = listOf("boczek"))),
            stepGroups = listOf(Group(items = listOf("Gotuj 2 godziny"))))
        val other = Recipe(title = "Bigos", ingredientGroups = listOf(Group(items = listOf("kapusta", "kiełbasa"))),
            stepGroups = listOf(Group(items = listOf("Gotuj 2 godziny"))))
        val m = RecipeDiff.marks(shown, other)
        assertEquals(listOf("staropolski"), marked("Bigos staropolski", m.title))
        assertEquals(listOf(emptyList(), listOf("boczek".indices)), m.ingredients)
        assertEquals(listOf(emptyList<IntRange>()), m.steps)
        assertEquals(2, m.changedLines)
    }
}
