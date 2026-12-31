package app.vee

import org.junit.Assert.*
import org.junit.Test

class AppResolverTest {
    private val sampleInstalled = listOf(
        Installed("WhatsApp", "com.whatsapp"),
        Installed("WhatsApp Business", "com.whatsapp.w4b"),
        Installed("Netflix", "com.netflix.mediaclient"),
        Installed("YouTube", "com.google.android.youtube"),
        Installed("Spotify", "com.spotify.music"),
        Installed("Google Maps", "com.google.android.apps.maps"),
        Installed("Chrome", "com.android.chrome"),
        Installed("InstaPay", "com.egyptianbanks.instapay"),
        Installed("MyBank", "com.example.banking.app"),
        Installed("Private Notes", "com.example.notes")
    )

    private val emptyBook = MemoryBook()

    @Test
    fun exactAndSynonymAndArabiziMatching() {
        val netflixOnly = sampleInstalled.filterNot { it.pkg == "com.whatsapp.w4b" }
        assertEquals("com.netflix.mediaclient", (AppResolver.resolve("نتفلكس", sampleInstalled, emptyBook) as AppMatch.Exact).app.pkg)
        assertEquals("com.netflix.mediaclient", (AppResolver.resolve("netfliks", sampleInstalled, emptyBook) as AppMatch.Exact).app.pkg)
        assertEquals("com.google.android.youtube", (AppResolver.resolve("يوتيوب", sampleInstalled, emptyBook) as AppMatch.Exact).app.pkg)
        assertEquals("com.spotify.music", (AppResolver.resolve("سبوتيفاي", sampleInstalled, emptyBook) as AppMatch.Exact).app.pkg)
        assertEquals("com.google.android.apps.maps", (AppResolver.resolve("خرايط", sampleInstalled, emptyBook) as AppMatch.Exact).app.pkg)
        assertEquals("com.whatsapp", (AppResolver.resolve("واتساب", netflixOnly, emptyBook) as AppMatch.Exact).app.pkg)
        assertEquals("com.whatsapp.w4b", (AppResolver.resolve("واتس الشغل", sampleInstalled, emptyBook) as AppMatch.Exact).app.pkg)
    }

    @Test
    fun ambiguousWhenPersonalAndBusinessWhatsappInstalled() {
        val match = AppResolver.resolve("واتساب", sampleInstalled, emptyBook)
        assertTrue(match is AppMatch.Ambiguous)
        val candidates = (match as AppMatch.Ambiguous).candidates.map { it.pkg }.toSet()
        assertEquals(setOf("com.whatsapp", "com.whatsapp.w4b"), candidates)
    }

    @Test
    fun blockedFinancialAndProtectedPackagesAlwaysRejected() {
        assertTrue(AppResolver.resolve("com.egyptianbanks.instapay", sampleInstalled, emptyBook) is AppMatch.Blocked)
        assertTrue(AppResolver.resolve("InstaPay", sampleInstalled, emptyBook) is AppMatch.Blocked)
        assertTrue(AppResolver.resolve("com.example.banking.app", sampleInstalled, emptyBook) is AppMatch.Blocked)
        assertTrue(AppResolver.resolve("MyBank", sampleInstalled, emptyBook) is AppMatch.Blocked)
    }

    @Test
    fun memoryBookExcludedAndAliasRespected() {
        val book = MemoryBook(
            items = listOf(MemoryItem(MemoryType.ALIAS, "افلامي", "*", "com.netflix.mediaclient", Origin.USER)),
            excluded = setOf("com.example.notes")
        )
        assertEquals("com.netflix.mediaclient", (AppResolver.resolve("افلامي", sampleInstalled, book) as AppMatch.Exact).app.pkg)
        assertTrue(AppResolver.resolve("com.example.notes", sampleInstalled, book) is AppMatch.Blocked)
        assertTrue(AppResolver.resolve("Private Notes", sampleInstalled, book) is AppMatch.Blocked)
    }

    @Test
    fun fuzzyMatchingFindsCloseTypo() {
        val match = AppResolver.resolve("spotfy", sampleInstalled, emptyBook)
        assertTrue(match is AppMatch.Exact)
        assertEquals("com.spotify.music", (match as AppMatch.Exact).app.pkg)
    }

    @Test
    fun recipeEncodingAndDeepLinks() {
        val netflixStep = PlanStep(id = "s1", op = PlanOp.UI_FIND_AND_ACT, appHint = AppRecipes.NETFLIX, params = mapOf("query" to "Dark Season 1"))
        val netflixRecipe = AppRecipes.build(netflixStep, AppRecipes.NETFLIX)
        assertTrue(netflixRecipe is RecipeSpec.DeepLink)
        assertEquals("https://www.netflix.com/search?q=Dark%20Season%201", (netflixRecipe as RecipeSpec.DeepLink).uri)
        assertTrue(netflixRecipe.fallbackToUi)

        val waStep = PlanStep(id = "s2", op = PlanOp.CHAT_PREPARE, appHint = AppRecipes.WHATSAPP, params = mapOf("message" to "أنا وصلت"))
        val waRecipe = AppRecipes.build(waStep, AppRecipes.WHATSAPP, localPhone = "+201001234567")
        assertTrue(waRecipe is RecipeSpec.DeepLink)
        assertTrue((waRecipe as RecipeSpec.DeepLink).uri.startsWith("whatsapp://send?phone=201001234567&text="))

        val missingPhone = AppRecipes.build(waStep, AppRecipes.WHATSAPP, localPhone = null)
        assertTrue(missingPhone is RecipeSpec.FallbackUi)
    }
}
