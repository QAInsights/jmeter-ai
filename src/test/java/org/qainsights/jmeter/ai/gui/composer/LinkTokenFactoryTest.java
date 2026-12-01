package org.qainsights.jmeter.ai.gui.composer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LinkTokenFactoryTest {

    @Test
    void detectsGitHubIssueAtPasteEnd() {
        String url = "https://github.com/QAInsights/jmeter-ai/issues/286";
        List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find(url, true);

        assertEquals(1, matches.size());
        assertEquals("jmeter-ai #286", matches.get(0).token().label());
        assertEquals(url, matches.get(0).token().serialized());
    }

    @Test
    void detectsGitHubPullRequestAndBareDomain() {
        String url = "github.com/QAInsights/jmeter-ai/pull/285";
        List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find("see " + url, true);

        assertEquals(1, matches.size());
        assertEquals("jmeter-ai #285", matches.get(0).token().label());
        assertEquals(url, matches.get(0).token().serialized());
    }

    @Test
    void detectsGitLabMergeRequest() {
        String url = "https://gitlab.com/performance/platform-tests/-/merge_requests/42";
        List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find(url, true);

        assertEquals(1, matches.size());
        assertEquals("platform-tests !42", matches.get(0).token().label());
    }

    @Test
    void detectsBareProviderHostsWithoutTreatingSuffixesAsUrls() {
        List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find(
                "Open github.com, not github.company", true);

        assertEquals(1, matches.size());
        assertEquals("github.com", matches.get(0).url());
        assertEquals("github.com", matches.get(0).token().label());
    }

    @Test
    void doesNotTokenizeAFileExtensionWhileTyping() {
        assertEquals(0, LinkTokenFactory.find(
                "https://github.com/QAInsights/jmeter-ai/blob/main/README.", false).size());
    }

    @Test
    void labelsNestedGitLabProjects() {
        List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find(
                "https://gitlab.com/group/sub/project/-/issues/7", true);

        assertEquals("project #7", matches.get(0).token().label());
    }

    @Test
    void keepsSentencePunctuationOutsideTheUrl() {
        List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find(
                "Use https://github.com/QAInsights/jmeter-ai.", true);

        assertEquals(1, matches.size());
        assertEquals("https://github.com/QAInsights/jmeter-ai", matches.get(0).url());
        assertEquals(".", matches.get(0).trailing());
    }


    @Test
    void keepsBalancedParenthesesInsideTheUrl() {
        String url = "https://github.com/QAInsights/jmeter-ai/blob/main/file_(final)";
        List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find(url, true);

        assertEquals(1, matches.size());
        assertEquals(url, matches.get(0).url());
        assertEquals("", matches.get(0).trailing());
    }

    @Test
    void canonicalizesCapitalizedSchemesForOpening() {
        assertEquals("https://github.com/QAInsights/jmeter-ai",
                LinkTokenFactory.normalizeUrl("HTTPS://github.com/QAInsights/jmeter-ai"));
    }

    @Test
    void directNestedGitLabProjectSummaryKeepsTheFullProjectPath() {
        ComposerToken token = LinkTokenFactory.tokenFor("https://gitlab.com/group/sub/project");

        assertEquals("GitLab Project · group/sub/project\n"
                + "https://gitlab.com/group/sub/project\n"
                + "Click to open in browser", token.tooltip());
    }


    @Test
    void directNestedGitLabPillLabelsUseTheProjectName() {
        ComposerToken token = LinkTokenFactory.tokenFor("https://gitlab.com/group/sub/project");

        assertEquals("group/project", token.label());
    }


    @Test
    void legacyNestedGitLabIssuePillUsesProjectAndNumber() {
        ComposerToken token = LinkTokenFactory.tokenFor("https://gitlab.com/group/sub/project/issues/42");

        assertEquals("project #42", token.label());
    }


    @Test
    void legacyGitLabNonNumericActionsAreNotItemLabels() {
        ComposerToken token = LinkTokenFactory.tokenFor("https://gitlab.com/group/project/issues/new");

        assertEquals("group/project", token.label());
    }

    @Test
    void legacyGitLabIssueTooltipMatchesItemType() {
        ComposerToken token = LinkTokenFactory.tokenFor("https://gitlab.com/group/sub/project/issues/42");

        assertTrue(token.tooltip().startsWith("GitLab Issue · group/sub/project #42\n"));
    }


    @Test
    void gitlabSubgroupNamedIssuesIsNotMistakenForAnAction() {
        ComposerToken token = LinkTokenFactory.tokenFor("https://gitlab.com/group/issues/project");

        assertEquals("group/project", token.label());
    }

    @Test
    void buildsStructuredTooltipDetailsForGitHubAndGitLabLinks() {
        ComposerToken ghPr = LinkTokenFactory.tokenFor("github.com/QAInsights/jmeter-ai/pull/285");
        assertEquals(
                "GitHub Pull Request · QAInsights/jmeter-ai #285\n"
                        + "https://github.com/QAInsights/jmeter-ai/pull/285\n"
                        + "Click to open in browser",
                ghPr.tooltip());

        ComposerToken glMr = LinkTokenFactory.tokenFor(
                "https://gitlab.com/performance/platform-tests/-/merge_requests/42");
        assertEquals(
                "GitLab Merge Request · performance/platform-tests !42\n"
                        + "https://gitlab.com/performance/platform-tests/-/merge_requests/42\n"
                        + "Click to open in browser",
                glMr.tooltip());
    }
}
