package io.github.dykyiroman.layerfence.toolwindow

import io.github.dykyiroman.layerfence.report.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeBuilderTest {
    private val builder = TreeBuilder(ROOT)

    @Test
    fun `a row is copied as a place and a message, a file as its path`() {
        val message = "App\\Domain\\Order must not depend on App\\Infrastructure\\Db (Domain on Infrastructure)"
        val tree = builder.build(succeeded(listOf(located(), located(line = null)), listOf(unread())))

        val pair = tree.last()
        assertEquals("Domain → Infrastructure", pair.copy)
        assertEquals("src/Domain/Order.php", pair.children.single().copy)
        assertEquals(
            listOf("src/Domain/Order.php $message", "src/Domain/Order.php:11 $message"),
            pair.children.single().children.map { it.copy },
        )
        assertEquals("src/Domain/Invoice.php:12 Syntax error, unexpected '}'", tree.first().children.single().copy)
    }

    @Test
    fun `pairs of layers come largest first and Other is last`() {
        val tree = builder.build(
            succeeded(
                listOf(
                    located(from = null, to = null, message = "first odd message"),
                    located(from = null, to = null, message = "second odd message"),
                    located(from = null, to = null, message = "third odd message"),
                    located(from = "Application", to = "Infrastructure"),
                    located(from = "Domain", to = "Infrastructure", dependent = "App\\A"),
                    located(from = "Domain", to = "Infrastructure", dependent = "App\\B"),
                    // Uncovered: one layer only, so it has no pair.
                    located(to = null, message = "X has uncovered dependency on Y (Domain)"),
                ),
            ),
        )

        assertEquals(listOf("Domain → Infrastructure", "Application → Infrastructure", "Other"), tree.map { it.text })
        assertEquals(listOf(2, 1, 4), tree.map { it.count })
    }

    @Test
    fun `a file shows its name and the folder from the project root`() {
        val file = builder.build(succeeded(listOf(located()))).single().children.single()

        assertEquals("Order.php", file.text)
        assertEquals("src/Domain", file.grey)
        assertEquals(Target("$ROOT/src/Domain/Order.php", null), file.target)
    }

    @Test
    fun `a violation shows the forbidden class, the line and the message of Deptrac`() {
        val row = builder.build(succeeded(listOf(located()))).single().children.single().children.single()

        assertEquals("App\\Infrastructure\\Db", row.text)
        assertEquals("line 11", row.grey)
        assertEquals("App\\Domain\\Order must not depend on App\\Infrastructure\\Db (Domain on Infrastructure)", row.tooltip)
        assertFalse(row.dimmed)
        assertEquals(Target("$ROOT/src/Domain/Order.php", 11), row.target)
    }

    @Test
    fun `Other shows the original message`() {
        val row = builder.build(succeeded(listOf(located(from = null, to = null, message = "something else"))))
            .single().children.single().children.single()

        assertEquals("something else", row.text)
    }

    @Test
    fun `violations of a file are ordered by line`() {
        val rows = builder.build(succeeded(listOf(located(line = 30), located(line = null), located(line = 4))))
            .single().children.single().children

        assertEquals(listOf("", "line 4", "line 30"), rows.map { it.grey })
    }

    @Test
    fun `skipped and uncovered rows are grey and say so`() {
        val tree = builder.build(
            succeeded(
                listOf(
                    located(severity = Severity.WARNING),
                    located(
                        to = null,
                        severity = Severity.WARNING,
                        message = "X has uncovered dependency on Y (Domain)",
                    ),
                ),
            ),
        )

        val rows = tree.map { it.children.single().children.single() }
        assertEquals(listOf("line 11 · skipped", "line 11 · uncovered"), rows.map { it.grey })
        assertTrue(rows.all { it.dimmed })
    }

    @Test
    fun `unread files come first, with line and reason`() {
        val tree = builder.build(succeeded(listOf(located()), listOf(unread(), unread("src/Domain/Broken.php", line = null))))

        val group = tree.first()
        assertEquals(NodeKind.UNREAD_GROUP, group.kind)
        assertEquals("Files Deptrac could not read", group.text)
        assertEquals(listOf("Invoice.php", "Broken.php"), group.children.map { it.text })
        assertEquals(listOf("line 12 · Syntax error, unexpected '}'", "syntax error"), group.children.map { it.grey })
        assertTrue(group.children.first().tooltip!!.contains("old Deptrac does not know newer PHP syntax"))
        assertEquals(Target("$ROOT/src/Domain/Invoice.php", 12), group.children.first().target)
    }

    @Test
    fun `a file that is not on this computer stays, marked and leading nowhere`() {
        val tree = builder.build(succeeded(listOf(located(found = false)), listOf(unread(found = false))))

        val file = tree.last().children.single()
        assertEquals("src/Domain · not found on this computer", file.grey)
        assertTrue(file.tooltip!!.contains("path mappings"))
        assertNull(file.target)
        assertNull(file.children.single().target)
        assertNull(tree.first().children.single().target)
        assertTrue(tree.first().children.single().grey.endsWith("not found on this computer"))
    }

    @Test
    fun `a folder outside the project is shown whole`() {
        val tree = TreeBuilder("/work/sho").build(succeeded(listOf(located())))

        assertEquals("$ROOT/src/Domain", tree.single().children.single().grey)
    }

    @Test
    fun `ids stay when lines move and the counts change`() {
        val before = builder.build(succeeded(listOf(located(line = 11))))
        val after = builder.build(succeeded(listOf(located(line = 14), located("src/Domain/Other.php"))))

        fun ids(nodes: List<ViolationNode>): List<String> = nodes.flatMap { listOf(it.id) + ids(it.children) }
        assertTrue(ids(after).containsAll(ids(before)))
    }

    @Test
    fun `equal messages in one file get different ids`() {
        val rows = builder.build(succeeded(listOf(located(line = 1), located(line = 2))))
            .single().children.single().children

        assertNotEquals(rows[0].id, rows[1].id)
    }
}
