package com.gaiaframework.gaia.core.model.desk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DeskReviewTest {
    private val id = "3ebb960e-dde5-45a5-9882-0782d1f02b14"
    private val otherId = "40ccb43a-a83c-47ff-940c-d6cab2a5251d"
    private val now = Instant.parse("2030-10-18T08:15:00Z")
    private val review =
        DeskItem(
            id,
            1,
            "pending",
            now.toString(),
            now.plusSeconds(60).toString(),
            DeskInput("document", "local", "Memo", body = "Untrusted file text."),
            listOf("Private"),
            "a".repeat(64),
        )

    @Test
    fun clockAndReviewIdentityBoundTheApprovalWindow() {
        assertTrue(review.canApprove(now))
        assertFalse(review.canApprove(now.plusSeconds(60)))
        assertFalse(review.copy(digest = "fake").canApprove(now))
        assertFalse(review.copy(details = emptyList()).canApprove(now))
        assertTrue(review.copy(details = emptyList()).canDecide(false, now))
        assertFalse(review.canDecide(false, now.plusSeconds(60)))
        assertFalse(review.copy(expiresAt = "invalid").canDecide(false, now))
        assertFalse(review.copy(status = "unknown").canApprove(now))
        assertFalse(review.copy(status = "dispatching").canApprove(now))
        assertTrue(review.copy(status = "completed").downloadable)
        assertFalse(review.downloadable)
    }

    @Test
    fun contactAndMessageAddressesMatchTheDeskContract() {
        val valid = "o'connor+test@sub.example.test"
        val contact = DeskInput("contact", "local", "Sam", email = valid)
        val mail = DeskInput("send", "google", "Memo", "work", to = listOf(valid), body = "Hello")
        assertTrue(contact.validReview())
        assertTrue(contact.copy(email = null, phone = "555").validReview())
        assertTrue(mail.validReview())
        assertTrue(mail.copy(cc = List(25) { "alias+$it@example.test" }).validReview())
        assertFalse(mail.copy(cc = List(26) { "alias+$it@example.test" }).validReview())
        assertTrue(validDeskEmail("a".repeat(241) + "@example.test"))
        val invalid =
            listOf(
                "person@company",
                "a..b@example.com",
                "a@-bad.test",
                "a@x.a",
                ".a@example.com",
                "a.@example.com",
                "a'@example.test",
                "a@example..test",
                "x@@example.com",
                "a".repeat(242) + "@example.test",
            )
        for (bad in invalid) {
            assertFalse(contact.copy(email = bad).validReview())
            assertFalse(contact.copy(otherEmails = listOf(bad)).validReview())
            assertFalse(mail.copy(to = listOf(bad)).validReview())
            assertFalse(mail.copy(kind = "draft", cc = listOf(bad)).validReview())
            assertFalse(review.copy(input = mail.copy(bcc = listOf(bad))).canApprove(now))
        }
    }

    @Test
    fun attachedMailRequiresACompleteDocumentFingerprint() {
        val mail = DeskInput("draft", "local", "Memo", attachmentId = otherId)
        val pending = review.copy(input = mail)
        val description = "Memo.docx · 59 bytes · SHA-256 "
        val scope = "Private to your GAIA account"
        val evidence = description + "a".repeat(64)
        assertFalse(pending.canApprove(now))
        assertFalse(pending.copy(details = listOf(scope, description + "a".repeat(63))).canApprove(now))
        assertFalse(pending.copy(details = listOf(evidence)).canApprove(now))
        assertFalse(pending.copy(details = listOf(scope, "Subject", evidence)).canApprove(now))
        assertTrue(pending.copy(details = listOf(scope, evidence)).canApprove(now))
    }

    @Test
    fun contactAndAttachmentEvidencePrecedeAnyProviderText() {
        val source = DeskRecipient("local", null, id, "v1", "sam@example.test")
        val input =
            DeskInput(
                "draft",
                "local",
                "Memo",
                to = listOf(source.email),
                recipientSources = listOf(source),
                attachmentId = otherId,
            )
        val scope = "Private to your GAIA account"
        val contacts = "Selected contacts · sam@example.test (local)"
        val evidence = "Memo.docx · 59 bytes · SHA-256 " + "f".repeat(64)
        val local = review.copy(input = input, details = listOf(scope, contacts, evidence))
        assertTrue(local.canApprove(now))
        assertFalse(local.copy(details = listOf(scope, evidence, contacts)).canApprove(now))
        assertFalse(local.copy(details = listOf(scope, "Selected contacts · other@example.test (local)", evidence)).canApprove(now))
        val remote = local.copy(input = input.copy(provider = "google", providerAccountId = "work"))
        assertTrue(remote.copy(details = listOf(contacts, evidence, "google · Work")).canApprove(now))
        assertFalse(remote.copy(details = listOf(contacts, "google · Work", evidence)).canApprove(now))
    }

    @Test
    fun compareOnlyTwoDistinctDocumentsFromOneSource() {
        val compare = DeskInput("compare", "local", "Memo changes", ids = listOf(id, otherId))
        assertTrue(compare.validReview())
        assertFalse(compare.copy(ids = listOf(id, id)).validReview())
        assertFalse(compare.copy(ids = listOf(id, "drive-record")).validReview())
        assertFalse(compare.copy(provider = "microsoft", providerAccountId = "work").validReview())
        assertTrue(compare.copy(provider = "google", providerAccountId = "work", ids = listOf("one", "two")).validReview())
    }

    @Test
    fun onlyListedRecipientsWithExplicitVerifiableSourcesCanBeApproved() {
        val source = DeskRecipient("local", null, id, "version", "sam@example.test")
        val mail =
            DeskInput(
                "send",
                "google",
                "Subject",
                "work",
                "Body",
                to = listOf(source.email),
                recipientSources = listOf(source),
            )
        assertTrue(mail.validReview())
        val changed = mail.copy(to = listOf("other@example.test"))
        assertFalse(changed.validReview())
        assertTrue(changed.copy(cc = listOf(source.email)).validReview())
        assertTrue(changed.copy(bcc = listOf(source.email)).validReview())
        assertFalse(changed.copy(cc = listOf("Sam@example.test")).validReview())
        assertFalse(changed.copy(bcc = listOf("other@example.test")).validReview())
        assertFalse(mail.copy(recipientSources = listOf(source.copy(version = ""))).validReview())
        assertFalse(mail.copy(recipientSources = listOf(source.copy(provider = "microsoft"))).validReview())
    }

    @Test
    fun selectedContactsShareOneLimitAcrossToCcAndBcc() {
        val sources = List(26) { DeskRecipient("google", "work", "contact$it", "v1", "user$it@example.test") }
        val mail =
            DeskInput(
                "send",
                "google",
                "Subject",
                "work",
                "Body",
                to = sources.take(10).map { it.email },
                cc = sources.drop(10).take(10).map { it.email },
                bcc = sources.drop(20).map { it.email },
                recipientSources = sources.take(25),
            )
        assertTrue(mail.validReview())
        assertFalse(mail.copy(recipientSources = sources).validReview())
    }

    @Test
    fun providerMailRequiresAnExplicitAccountAudienceAndDestination() {
        val mail = DeskInput("send", "google", "Subject", "work", "Message", to = listOf("sam@example.test"))
        assertTrue(mail.validReview())
        assertFalse(mail.copy(to = null).validReview())
        assertFalse(mail.copy(providerAccountId = null).validReview())
        assertFalse(mail.copy(resourceId = "id").validReview())
        assertFalse(mail.copy(attachmentId = "/tmp/file").validReview())
        val label = DeskInput("organize", "google", "Inbox", "work", ids = listOf("record"), action = "unlabel")
        assertFalse(label.validReview())
        assertTrue(label.copy(destinationId = "Label_9").validReview())
        assertFalse(label.copy(provider = "microsoft", destinationId = "Label_9").validReview())
        assertFalse(label.copy(action = "delete").validReview())
    }
}
