package de.plushnikov.intellij.plugin.action.lombok;

import com.intellij.java.language.psi.PsiClass;
import com.intellij.java.language.psi.PsiField;
import com.intellij.java.language.psi.PsiModifier;
import consulo.language.editor.refactoring.rename.RenameProcessor;
import consulo.document.Document;
import consulo.language.psi.PsiDocumentManager;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.localize.LocalizeValue;
import consulo.logging.Logger;
import consulo.lombok.processor.ProcessorUtil;
import consulo.project.Project;
import consulo.ui.annotation.RequiredUIAccess;
import consulo.ui.ex.awt.DialogWrapper;
import consulo.ui.ex.awt.Messages;
import consulo.undoRedo.CommandProcessor;
import consulo.undoRedo.builder.RunnableCommandBuilder;
import consulo.util.lang.StringUtil;
import de.plushnikov.intellij.plugin.LombokBundle;
import de.plushnikov.intellij.plugin.processor.clazz.log.*;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public class LombokLoggerHandler extends BaseLombokHandler {
  private static final Logger LOG = Logger.getInstance(LombokLoggerHandler.class);

  /**
   * The rename of the logger field is a refactoring of its own, which cannot start inside a write action: the handler takes
   * the write actions itself.
   */
  @Override
  @SuppressWarnings("deprecation")
  public boolean startInWriteAction() {
    return false;
  }

  @Override
  public @Nullable PsiElement getElementToMakeWritable(@Nonnull PsiFile currentFile) {
    return currentFile;
  }

  @Override
  @RequiredUIAccess
  protected void processClass(@Nonnull PsiClass psiClass) {
    final Collection<AbstractLogProcessor> logProcessors = Arrays.asList(
      ProcessorUtil.getProcessor(CommonsLogProcessor.class),
      ProcessorUtil.getProcessor(JBossLogProcessor.class),
      ProcessorUtil.getProcessor(Log4jProcessor.class),
      ProcessorUtil.getProcessor(Log4j2Processor.class),
      ProcessorUtil.getProcessor(LogProcessor.class),
      ProcessorUtil.getProcessor(Slf4jProcessor.class),
      ProcessorUtil.getProcessor(XSlf4jProcessor.class),
      ProcessorUtil.getProcessor(FloggerProcessor.class),
      ProcessorUtil.getProcessor(CustomLogProcessor.class));

    final String lombokLoggerName = AbstractLogProcessor.getLoggerName(psiClass);
    final boolean lombokLoggerIsStatic = AbstractLogProcessor.isLoggerStatic(psiClass);

    // the fields are replaced one after another, each once its rename is done
    Set<PsiField> processedFields = new HashSet<>();
    CompletableFuture<?> processed = CompletableFuture.completedFuture(null);
    for (AbstractLogProcessor logProcessor : logProcessors) {
      String loggerType = logProcessor.getLoggerType(psiClass); // null when the custom log's declaration is invalid
      if (loggerType == null) {
        continue;
      }
      for (PsiField psiField : psiClass.getFields()) {
        if (!processedFields.contains(psiField) && psiField.getType().equalsToText(loggerType)
          && checkLoggerField(psiField, lombokLoggerName, lombokLoggerIsStatic)) {
          processedFields.add(psiField);
          processed = processed.thenCompose(ignored -> processLoggerField(psiField, psiClass, logProcessor, lombokLoggerName));
        }
      }
    }
    processed.whenComplete((ignored, error) -> {
      if (error != null) {
        LOG.error(error);
      }
    });
  }

  /**
   * @return completes on the UI thread once the field is replaced by the annotation, or left as it is when its rename was
   * not done
   */
  @RequiredUIAccess
  private static CompletableFuture<?> processLoggerField(@Nonnull PsiField psiField,
                                                         @Nonnull PsiClass psiClass,
                                                         @Nonnull AbstractLogProcessor logProcessor,
                                                         @Nonnull String lombokLoggerName) {
    Project project = psiField.getProject();
    CompletableFuture<Boolean> renamed;
    if (!lombokLoggerName.equals(psiField.getName())) {
      RenameProcessor processor = new RenameProcessor(project, psiField, lombokLoggerName, false, false);
      // a failed rename is logged by the processor
      renamed = processor.runAsync().handle((done, error) -> error == null && Boolean.TRUE.equals(done));
    }
    else {
      renamed = CompletableFuture.completedFuture(Boolean.TRUE);
    }

    return renamed.thenAccept(done -> {
      if (!done || project.isDisposed() || !psiField.isValid() || !psiClass.isValid()) {
        return;
      }
      String annotation = logProcessor.getSupportedAnnotationClasses()[0];
      PsiFile file = psiClass.getContainingFile();
      Document document = file == null ? null : PsiDocumentManager.getInstance(project).getDocument(file);
      RunnableCommandBuilder<?, ?> command = CommandProcessor.getInstance().newCommand();
      if (document != null) {
        command = command.document(document);
      }
      command
        .project(project)
        .name(LocalizeValue.localizeTODO("Add @" + StringUtil.getShortName(annotation)))
        .inWriteAction()
        .run(() -> {
          addAnnotation(psiClass, annotation);

          psiField.delete();
        });
    });
  }

  private static boolean checkLoggerField(@Nonnull PsiField psiField, @Nonnull String lombokLoggerName, boolean lombokLoggerIsStatic) {
    if (!isValidLoggerField(psiField, lombokLoggerName, lombokLoggerIsStatic)) {
      String messageText =
        LombokBundle.message("dialog.message.logger.field.s.not.private.sfinal.field.named.s.refactor.anyway", psiField.getName(),
                             lombokLoggerIsStatic ? 1 : 0, lombokLoggerName);
      int result = Messages.showOkCancelDialog(messageText, LombokBundle.message("dialog.title.attention"), Messages.getQuestionIcon());
      return DialogWrapper.OK_EXIT_CODE == result;
    }
    return true;
  }

  private static boolean isValidLoggerField(@Nonnull PsiField psiField, @Nonnull String lombokLoggerName, boolean lombokLoggerIsStatic) {
    boolean isPrivate = psiField.hasModifierProperty(PsiModifier.PRIVATE);
    boolean isStatic = lombokLoggerIsStatic == psiField.hasModifierProperty(PsiModifier.STATIC);
    boolean isFinal = psiField.hasModifierProperty(PsiModifier.FINAL);
    boolean isProperlyNamed = lombokLoggerName.equals(psiField.getName());

    return isPrivate && isStatic && isFinal && isProperlyNamed;
  }
}
