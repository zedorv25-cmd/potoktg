package org.telegram.ui;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import com.google.mlkit.nl.translate.TranslateLanguage;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** «Перевод постов»: на какой язык переводить и какие языковые пакеты скачаны. */
public class PotokTranslateSettings extends BaseFragment {

    private LinearLayout list;
    private final Set<String> downloading = new HashSet<>();

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(LocaleController.getString(R.string.PotokTranslateSettings));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });
        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        fragmentView = scroll;
        refresh();
        return fragmentView;
    }

    private List<String> languages() {
        ArrayList<String> codes = new ArrayList<>(Arrays.asList("ru", "en", "tr", "uk", "ar", "fa"));
        for (String code : TranslateLanguage.getAllLanguages()) {
            if (!codes.contains(code)) codes.add(code);
        }
        return codes;
    }

    private TextSettingsCell addRow(String text, String value, View.OnClickListener onClick) {
        TextSettingsCell cell = new TextSettingsCell(list.getContext());
        cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        cell.setTextAndValue(text, value, true);
        cell.setOnClickListener(onClick);
        list.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return cell;
    }

    private void refresh() {
        PotokTranslator.downloaded().addOnSuccessListener(have -> {
            if (list == null) return;
            list.removeAllViews();
            addRow(LocaleController.getString(R.string.PotokTranslateTo), PotokTranslator.name(PotokTranslator.target()), v -> chooseTarget());
            View gap = new View(list.getContext());
            list.addView(gap, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 12));
            for (String code : languages()) {
                int status = downloading.contains(code) ? R.string.PotokTranslateDownloading
                        : have.contains(code) ? R.string.PotokTranslateReady : R.string.PotokDownload;
                addRow(PotokTranslator.name(code), LocaleController.getString(status), v -> onLanguage(code, have.contains(code)));
            }
        });
    }

    private void chooseTarget() {
        List<String> codes = languages();
        CharSequence[] names = new CharSequence[codes.size()];
        for (int i = 0; i < names.length; i++) names[i] = PotokTranslator.name(codes.get(i));
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(LocaleController.getString(R.string.PotokTranslateTo));
        builder.setItems(names, (d, which) -> {
            PotokTranslator.setTarget(codes.get(which));
            refresh();
        });
        showDialog(builder.create());
    }

    private void onLanguage(String code, boolean have) {
        if (downloading.contains(code) || TranslateLanguage.ENGLISH.equals(code)) return;
        if (have) {
            AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
            builder.setTitle(PotokTranslator.name(code));
            builder.setMessage(LocaleController.getString(R.string.PotokTranslateDeleteText));
            builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
            builder.setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) ->
                    PotokTranslator.delete(code).addOnCompleteListener(t -> refresh()));
            showDialog(builder.create());
        } else {
            downloading.add(code);
            refresh();
            PotokTranslator.download(code).addOnCompleteListener(t -> {
                downloading.remove(code);
                if (!t.isSuccessful() && getParentActivity() != null) {
                    Toast.makeText(getParentActivity(), LocaleController.getString(R.string.PotokTranslateFailed), Toast.LENGTH_SHORT).show();
                }
                refresh();
            });
        }
    }
}
