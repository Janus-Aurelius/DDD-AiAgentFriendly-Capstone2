package com.retail.pim.bootstrap.architecture;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import java.util.Map;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Guardrails for the backend's context and layer boundaries. */
@AnalyzeClasses(packages = "com.retail.pim", importOptions = {ImportOption.DoNotIncludeTests.class})
public class ArchUnitBoundaryTest {
    private static final String PIM = "com.retail.pim.";
    static final Set<String> CONTEXTS = Set.of("catalog", "compliance", "dam", "localization", "syndication", "taxonomy");

    // Preserve current wiring annotations only. Framework API calls still violate the rule.
    private static final Map<String, Set<String>> DOMAIN_WIRING = Map.of(
            PIM + "catalog.domain.compliance.ApparelCompliancePolicy", Set.of("org.springframework.stereotype.Component"),
            PIM + "catalog.domain.compliance.ElectronicsCompliancePolicy", Set.of("org.springframework.stereotype.Component"),
            PIM + "catalog.domain.compliance.CompositeCategoryCompliancePolicy",
                    Set.of("org.springframework.stereotype.Component", "org.springframework.context.annotation.Primary"),
            PIM + "localization.domain.service.RegionRuleRegistry", Set.of("org.springframework.stereotype.Component"),
            PIM + "localization.domain.service.UomConverter", Set.of("org.springframework.stereotype.Service"),
            PIM + "syndication.domain.service.CategoryMappingTemplateRegistry", Set.of("org.springframework.stereotype.Component"));

    @ArchTest
    static final ArchRule applicationEntryPointBelongsToBootstrap = classes()
            .that().resideInAPackage("com.retail.pim..")
            .should(new ArchCondition<>("declare a static main only in PimApplication") {
                @Override
                public void check(JavaClass type, ConditionEvents events) {
                    boolean declaresMain = type.getMethods().stream().anyMatch(method ->
                            method.getName().equals("main") && method.getModifiers().contains(JavaModifier.STATIC));
                    if (declaresMain && !type.getName().equals(PIM + "bootstrap.PimApplication")) {
                        events.add(SimpleConditionEvent.violated(type, type.getName() + " declares a static main"));
                    }
                }
            });

    @ArchTest
    static final ArchRule sharedKernelMustBePureJava = classes()
            .that().resideInAPackage("com.retail.pim.shared..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "jakarta.validation..", "com.retail.pim.shared..");

    @ArchTest
    static final ArchRule domainMustNotDependOnInfrastructureOrPresentation = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("..infrastructure..", "..presentation..");

    @ArchTest
    static final ArchRule applicationDoesNotDependOnPresentation = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat()
            .resideInAPackage("..presentation..");

    @ArchTest
    static final ArchRule domainFrameworkBoundary = classes()
            .that().resideInAPackage("com.retail.pim..domain..")
            .should(new ArchCondition<>("avoid framework dependencies in domain classes") {
                @Override
                public void check(JavaClass type, ConditionEvents events) {
                    for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
                        String target = dependency.getTargetClass().getName();
                        if (isFramework(target) && !DOMAIN_WIRING.getOrDefault(type.getName(), Set.of()).contains(target)) {
                            events.add(SimpleConditionEvent.violated(type, dependency.getDescription()));
                        }
                    }
                }
            });

    @ArchTest
    static final ArchRule contextApiBoundary = classes()
            .that().resideInAnyPackage(CONTEXTS.stream().map(c -> PIM + c + "..").toArray(String[]::new))
            .should(new ArchCondition<>("use published APIs across bounded contexts") {
                @Override
                public void check(JavaClass type, ConditionEvents events) {
                    String owner = context(type.getPackageName());
                    for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
                        JavaClass target = dependency.getTargetClass();
                        String targetContext = context(target.getPackageName());
                        if (CONTEXTS.contains(targetContext) && !owner.equals(targetContext)
                                && !isPublished(type.getName(), target, targetContext)) {
                            events.add(SimpleConditionEvent.violated(type, dependency.getDescription()));
                        }
                    }
                }
            });

    @ArchTest
    static final ArchRule redisAdaptersDoNotReadRelationalStorage = noClasses()
            .that().resideInAPackage("com.retail.pim.syndication.infrastructure.redis..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("org.springframework.jdbc..", "java.sql..", "javax.sql..", "jakarta.persistence..");

    private static String context(String packageName) {
        return packageName.startsWith(PIM) ? packageName.substring(PIM.length()).split("\\.", 2)[0] : "";
    }

    private static boolean isFramework(String type) {
        return type.startsWith("org.springframework.") || type.startsWith("org.hibernate.")
                || type.startsWith("jakarta.persistence.") || type.startsWith("javax.persistence.")
                || type.startsWith("jakarta.transaction.") || type.startsWith("javax.transaction.");
    }

    private static boolean isPublished(String caller, JavaClass target, String owner) {
        String pkg = target.getPackageName();
        String root = PIM + owner + ".";
        return inPackage(pkg, root + "application.facades")
                || inPackage(pkg, root + "application.ports")
                || inPackage(pkg, root + "domain.events")
                || target.getName().equals(PIM + "catalog.domain.valueobjects.AttributeValue")
                || target.getName().equals(PIM + "catalog.domain.valueobjects.AttributeValue$AttributeType")
                || (caller.equals(PIM + "compliance.infrastructure.gate.CompliancePublishGate")
                    && Set.of(PIM + "catalog.domain.model.ProductFamily", PIM + "catalog.domain.service.PublishabilityGate")
                            .contains(target.getName()));
    }

    private static boolean inPackage(String actual, String root) {
        return actual.equals(root) || actual.startsWith(root + ".");
    }
}
