package margin.core.vault

import org.junit.Assert.*
import org.junit.Test

class LinkResolverTest {
    private val notes = listOf("Welcome.md", "Notes/Lorem.md", "Notes/Dolor.md", "Archive/Dolor.md", "Deep/a/b/Lorem.md")

    @Test fun byName() = assertEquals("Notes/Lorem.md", LinkResolver.resolve("Lorem", "Welcome.md", notes))
    @Test fun prefersSameFolder() = assertEquals("Archive/Dolor.md", LinkResolver.resolve("Dolor", "Archive/x.md", notes))
    @Test fun byPath() = assertEquals("Deep/a/b/Lorem.md", LinkResolver.resolve("Deep/a/b/Lorem", "Welcome.md", notes))
    @Test fun partialPath() = assertEquals("Deep/a/b/Lorem.md", LinkResolver.resolve("b/Lorem", "Welcome.md", notes))
    @Test fun caseInsensitive() = assertEquals("Welcome.md", LinkResolver.resolve("welcome", "Notes/Lorem.md", notes))
    @Test fun withExtension() = assertEquals("Welcome.md", LinkResolver.resolve("Welcome.md", "x.md", notes))
    @Test fun missing() = assertNull(LinkResolver.resolve("Nope", "x.md", notes))
}
