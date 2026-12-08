package etalii.adp.fbl.routing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.Finding;
import etalii.adp.fbl.SourceLocation;
import etalii.adp.fbl.document.BodySettings;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.rule.BodyReading;

/**
 * Reading a folder subject (FBL §10.2, §10.3): file by file, in the ordinal order of the files' relative paths, each
 * file a body of its own read in its file rule's family by the rules that name that file rule. A file that cannot be
 * read is reported where it is and the rest is read, since a folder subject has no primary file. Writing a folder
 * (FBL §10.4) is not built: it is read-only.
 */
public final class FolderReading {

    private FolderReading() {
    }

    /** The model of a folder subject: every selected file's elements and findings, each finding at its file. */
    public static FblModel read(FblBinding binding, Path folder, FblOptions options) {
        List<FblElement> elements = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();
        for (FolderFile file : FolderSubject.files(binding, folder)) {
            byte[] bytes;
            try {
                bytes = Files.readAllBytes(file.fullPath());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            FblModel model = BodyReading.read(bytes, fileBinding(binding, file), options.withFileName(file.relativePath())).toModel();
            elements.addAll(model.elements());
            for (Finding finding : model.findings()) {
                SourceLocation at = finding.location();
                findings.add(at == null ? finding
                        : new Finding(finding.code(), finding.severity(), finding.message(), new SourceLocation(file.relativePath(), at.line(), at.column(), at.length())));
            }
        }
        return new FblModel(elements, findings, false);
    }

    /** The binding one file of a folder is read with: a file body of its rule's family, and the rules that name that file rule. */
    private static FblBinding fileBinding(FblBinding binding, FolderFile file) {
        Predicate<Rule> reads = rule -> rule.files().isEmpty() || file.rule().name() != null && rule.files().contains(file.rule().name());
        BodySettings body = new BodySettings(false, file.rule().family(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                BodySettings.DEFAULT_SETTLE, false);
        return new FblBinding(binding.name(), binding.title(), binding.claims(), body, binding.plugin(), binding.readOnly() != null ? binding.readOnly() : "",
                binding.text(), binding.header(), binding.comment(), binding.reportUnmatched(), binding.blocks(), binding.sections(),
                binding.elements().stream().filter(reads).toList(), binding.relations().stream().filter(reads).toList(), binding.registration(), binding.template(), binding.documentId());
    }
}
