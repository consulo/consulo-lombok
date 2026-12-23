package de.plushnikov.intellij.plugin.extension.postfix;

import com.intellij.java.impl.refactoring.introduceVariable.InputValidator;
import com.intellij.java.impl.refactoring.introduceVariable.IntroduceVariableHandler;
import com.intellij.java.impl.refactoring.introduceVariable.IntroduceVariableSettings;
import com.intellij.java.impl.refactoring.ui.TypeSelectorManagerImpl;
import com.intellij.java.language.psi.PsiClassType;
import com.intellij.java.language.psi.PsiExpression;
import com.intellij.java.language.psi.PsiType;
import consulo.application.ApplicationManager;
import consulo.codeEditor.Editor;
import consulo.language.editor.refactoring.introduce.inplace.OccurrencesChooser;
import consulo.language.psi.PsiElement;
import consulo.language.psi.scope.GlobalSearchScope;
import consulo.project.Project;
import consulo.ui.annotation.RequiredUIAccess;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

public class IntroduceLombokVariableHandler extends IntroduceVariableHandler {
  private final String selectedTypeFQN;

  IntroduceLombokVariableHandler(String selectedTypeFQN) {
    this.selectedTypeFQN = selectedTypeFQN;
  }

  @Override
  @RequiredUIAccess
  public CompletableFuture<@Nullable IntroduceVariableSettings> getSettingsAsync(Project project,
                                                                               Editor editor,
                                                                               PsiExpression expr,
                                                                               PsiExpression[] occurrences,
                                                                               TypeSelectorManagerImpl typeSelectorManager,
                                                                               boolean declareFinalIfAll,
                                                                               boolean anyAssignmentLHS,
                                                                               InputValidator validator,
                                                                               PsiElement anchor,
                                                                               OccurrencesChooser.ReplaceChoice replaceChoice) {
    if (ApplicationManager.getApplication().isUnitTestMode()) {
      return CompletableFuture.completedFuture(getIntroduceVariableSettings(project, new UnitTestMockVariableSettings(expr)));
    }
    return super.getSettingsAsync(project, editor, expr, occurrences, typeSelectorManager, declareFinalIfAll, anyAssignmentLHS,
                                  validator, anchor, replaceChoice)
      .thenApply(variableSettings -> variableSettings == null ? null : getIntroduceVariableSettings(project, variableSettings));
  }

  private IntroduceVariableSettings getIntroduceVariableSettings(Project project, IntroduceVariableSettings variableSettings) {
    final PsiClassType psiClassType = PsiType.getTypeByName(selectedTypeFQN, project, GlobalSearchScope.projectScope(project));
    return new IntroduceVariableSettingsDelegate(variableSettings, psiClassType);
  }

  private static class UnitTestMockVariableSettings implements IntroduceVariableSettings {
    private final PsiExpression expr;

    UnitTestMockVariableSettings(PsiExpression expr) {
      this.expr = expr;
    }

    @Override
    public String getEnteredName() {
      return "foo";
    }

    @Override
    public boolean isReplaceAllOccurrences() {
      return false;
    }

    @Override
    public boolean isDeclareFinal() {
      return false;
    }

    @Override
    public boolean isReplaceLValues() {
      return false;
    }

    @Override
    public PsiType getSelectedType() {
      return expr.getType();
    }

    @Override
    public boolean isOK() {
      return true;
    }
  }
}
