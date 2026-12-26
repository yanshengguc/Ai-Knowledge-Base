#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Run reviewed unit/standalone tests without starting the real application.

Usage: python scripts/test-offline.py [--list | --dry-run] [--test ATest,BTest]
       python scripts/test-offline.py --maven <mvn executable>

Maven runs with -o: dependencies/plugins must already be cached. This runner
does not load application-local config or credentials. The allowlist is an
explicit review boundary, not a network sandbox; review new tests and changed
dependencies before adding them. No free-form Maven flag passthrough.
"""
import argparse
from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
EXCLUDED_GROUPS = "integration,e2e,maintenance"
# Reviewed through 2026-10-08: local fixtures/Mockito/standalone MVC, no full Boot context.
OFFLINE_TESTS = (
    "AdminServiceTest", "AdminUserPaginationTest", "BackendInputBoundaryAndConcurrencyTest", "FileAccessControlTest",
    "AgentCancellationTest", "ChatAndRetrievalAuthGuardTest", "ChatCancellationTest", "ChatKnowledgeCatalogTest", "ChatRunControllerTest", "ChatRunRegistryTest", "ChatScopeAndInlineCitationTest",
    "ChunkServiceSaveTest",
    "FileContentTest", "FileDeleteGuardTest", "FileSearchRankingTest", "FileSearchServiceIsolationTest",
    "FileServiceImplTest", "FileUploadBoundaryTest", "DocumentNoteOutlineTest", "GraphServiceTest",
    "IndexingPostVerifyTest", "IndexingReindexTest", "IndexingCompletionStateTest", "ExternalCleanupRetryTest", "FileIndexRecoveryTest", "FileIndexRetryServiceTest", "FileIndexRetryControllerTest", "FileOperationClaimTest", "JwtUtilTest",
    "JwtWhitelistNormalizationTest", "KnowledgeAddValidationTest",
    "KnowledgeAndFileUserContextGuardTest",
    "KnowledgeCacheLockRetryTest", "KnowledgeCategoriesTest",
    "KnowledgeDeleteCascadeTest", "KnowledgeDtoValidationContractTest",
    "LearningRecordControllerTest", "LearningRecordServiceTest",
    "LearningAttemptControllerTest", "LearningAttemptServiceTest",
    "LearningReviewScheduleServiceTest", "LearningReviewServiceTest", "LearningCriteriaServiceTest",
    "LearningFeedbackProtocolTest", "LearningFeedbackServiceTest", "LearningFeedbackControllerTest",
    "LearningFeedbackHistoryServiceTest", "LearningFeedbackHistoryControllerTest",
    "LearningProfileControllerTest", "LearningProfileServiceTest",
    "LearningSelfCheckControllerTest", "LearningSelfCheckServiceTest",
    "ListPaginationTest", "LongTermMemoryServiceImplTest", "DurableMemoryServiceTest", "MemoryControllerTest",
    "MarkdownOutlineParserTest", "OutlineIndexServiceTest", "OutlineRebuildSafetyTest", "OwnershipUserIdIsolationTest", "ParentChildAndAgentStreamTest", "ParserFactoryTest",
    "PdfParserTest", "PromptServiceImplTest", "QueryRewriteAndMetaTest", "RateLimitServiceTest",
    "RerankScoreFilterTest", "RetrievalLocateContractTest", "RetrievalServiceImplTest", "RetrievalCacheVisibilityTest",
    "RetrievalServiceTreeBoostTest", "SimpleTextSplitterTest",
    "StructureAwareSplitterTest", "TokenCostCalculationTest", "TokenUsageServiceAndMapperTest", "ToolAuthLockoutAndReadGuardTest", "ToolLlmMcpAndControllerGuardTest", "ToolRegistryImplTest",
    "ToolTraceSummarizerTest", "UploadGenerationAndOutlineGuardTest", "UrlImportServiceTest", "UserServiceLoginValidationTest", "VectorInitializationTest", "VectorRetrievalDegradationTest", "VectorStoreDeleteRetryTest", "WaypointServiceTest", "WebSearchToolTest",
)


def main(argv=None, command_prefix=None, project_root=None):
    parser = argparse.ArgumentParser(description="Reviewed offline Java test runner (Maven cache required)")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--list", action="store_true", help="List reviewed classes without launching Maven")
    mode.add_argument("--dry-run", action="store_true", help="Print selection/command without launching Maven")
    parser.add_argument("--test", help="Comma-separated reviewed class names; no wildcards/method patterns")
    parser.add_argument("--maven", default="mvn", help="Maven executable name or absolute path")
    try:
        args = parser.parse_args(argv)
    except SystemExit as error:
        return error.code
    if args.test is None:
        selected = list(OFFLINE_TESTS)
    else:
        selected = [name.strip() for name in args.test.split(",")]
        if any(name not in OFFLINE_TESTS for name in selected) or len(selected) != len(set(selected)):
            print("Selection rejected: use unique class names shown by --list; live/unknown tests are excluded.", file=sys.stderr)
            return 2
    if not selected:
        print("Empty reviewed selection rejected; default Maven discovery is forbidden.", file=sys.stderr)
        return 2
    task_root = Path(project_root) if project_root is not None else ROOT
    source_root = task_root / "src" / "test" / "java"
    for name in selected:
        files = list(source_root.rglob(name + ".java"))
        if len(files) != 1:
            print("Reviewed test missing or ambiguous: " + name, file=sys.stderr)
            return 1
        source = files[0].read_text(encoding="utf-8")
        if (re.search(r"^\s*@SpringBootTest\b", source, re.M)
                or re.search(r'^\s*@Tag\(\s*"(?:integration|e2e|maintenance)"', source, re.M)):
            print("Reviewed test now requires an external context/category: " + name, file=sys.stderr)
            return 1
    print("Reviewed offline selection: %d classes" % len(selected), flush=True)
    if args.list:
        print("\n".join(selected))
        return 0
    prefix = list(command_prefix) if command_prefix is not None else [args.maven]
    command = prefix + ["-o", "-Dtest=" + ",".join(selected),
                        "-DexcludedGroups=" + EXCLUDED_GROUPS, "test"]
    if args.dry_run:
        print(subprocess.list2cmdline(command))
        return 0
    if command_prefix is None:
        executable = shutil.which(args.maven)
        if executable is None:
            print("Maven executable unavailable; use --maven with an installed path.", file=sys.stderr)
            return 1
        command[0] = executable
    try:
        result = subprocess.run(command, cwd=task_root, check=False)
    except OSError:
        print("Maven failed to start.", file=sys.stderr)
        return 1
    if result.returncode != 0:
        print("Maven failed: exit=%d. Inspect output; no successful verification is claimed." % result.returncode, file=sys.stderr)
    else:
        print("Maven command finished with exit=0; inspect Surefire counts for actual test coverage.")
    return result.returncode


if __name__ == "__main__":
    sys.exit(main())
