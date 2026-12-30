package com.cmg.bedrock;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Enforces the hexagonal dependency rule: adapters depend inward, the core depends on nothing
 * outside.
 */
@AnalyzeClasses(packages = "com.cmg.bedrock", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

  @ArchTest
  static final ArchRule domainDependsOnNothingElseInTheService =
      noClasses()
          .that()
          .resideInAPackage("com.cmg.bedrock.domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "com.cmg.bedrock.application..",
              "com.cmg.bedrock.adapter..",
              "org.springframework..",
              "software.amazon..",
              "jakarta.servlet..");

  @ArchTest
  static final ArchRule applicationDoesNotDependOnAdapters =
      noClasses()
          .that()
          .resideInAPackage("com.cmg.bedrock.application..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "com.cmg.bedrock.adapter..", "software.amazon..", "jakarta.servlet..");

  @ArchTest
  static final ArchRule inboundAdaptersDoNotDependOnOutboundAdapters =
      noClasses()
          .that()
          .resideInAPackage("com.cmg.bedrock.adapter.in..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("com.cmg.bedrock.adapter.out..");

  @ArchTest
  static final ArchRule outboundAdaptersDoNotDependOnInboundAdapters =
      noClasses()
          .that()
          .resideInAPackage("com.cmg.bedrock.adapter.out..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("com.cmg.bedrock.adapter.in..");
}
