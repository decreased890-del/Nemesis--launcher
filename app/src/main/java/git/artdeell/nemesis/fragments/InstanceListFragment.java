package git.artdeell.nemesis.fragments;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.backgrounds.WallpaperTheme;
import git.artdeell.nemesis.instances.DisplayInstance;
import git.artdeell.nemesis.instances.InstanceIconProvider;
import git.artdeell.nemesis.instances.InstanceMeta;
import git.artdeell.nemesis.instances.Instances;
import git.artdeell.nemesis.ui.Motion;

/** "Select Instance" modal: the list of instances over the home artwork. */
public class InstanceListFragment extends Fragment {
    public static final String TAG = "InstanceListFragment";

    private static final int ROW_HEIGHT_DP = 38;

    private Instances mInstances;
    private LinearLayout mList;
    private TextView mEmpty;
    private PopupWindow mMenuWindow;

    public InstanceListFragment() {
        super(R.layout.fragment_instance_list);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mList = view.findViewById(R.id.instance_list_grid);
        mEmpty = view.findViewById(R.id.instance_list_empty);

        view.findViewById(R.id.instance_list_create).setOnClickListener(v ->
                Tools.swapFragment(requireActivity(), ProfileTypeSelectFragment.class,
                        ProfileTypeSelectFragment.TAG, null));
        view.findViewById(R.id.instance_list_close).setOnClickListener(
                v -> Tools.backToMainMenu(requireActivity()));
        WallpaperTheme.applyToViewTree(view, WallpaperTheme.current(requireContext()));
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
    }

    @Override
    public void onDestroyView() {
        if (mMenuWindow != null) {
            mMenuWindow.dismiss();
            mMenuWindow = null;
        }
        mList = null;
        mEmpty = null;
        super.onDestroyView();
    }

    private void reload() {
        try {
            mInstances = Instances.loadDisplay();
        } catch (IOException e) {
            Tools.showError(requireContext(), e);
            return;
        }
        rebuild();
    }

    private void rebuild() {
        if (mList == null) return;
        mList.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        List<DisplayInstance> instances = mInstances == null ? new ArrayList<>() : mInstances.list;
        for (int i = 0; i < instances.size(); i++) {
            DisplayInstance instance = instances.get(i);
            View row = inflater.inflate(R.layout.item_instance_card, mList, false);
            bindRow(row, instance, i == mInstances.selectedIndex);
            mList.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));
        }
        mEmpty.setVisibility(instances.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void bindRow(View row, DisplayInstance instance, boolean selected) {
        ImageView thumbnail = row.findViewById(R.id.instance_card_thumb);
        thumbnail.setImageDrawable(InstanceIconProvider.fetchIcon(getResources(), instance));
        // Rounded thumbnail corners on every supported platform version
        thumbnail.setClipToOutline(true);

        String name = Tools.validOrNullString(instance.name);
        ((TextView) row.findViewById(R.id.instance_card_name))
                .setText(name == null ? getString(R.string.unnamed) : name);
        ((TextView) row.findViewById(R.id.instance_card_meta))
                .setText(InstanceMeta.describe(requireContext(), instance));

        row.setSelected(selected);
        row.findViewById(R.id.instance_card_play).setVisibility(selected ? View.VISIBLE : View.GONE);
        WallpaperTheme.applyToViewTree(row, WallpaperTheme.current(requireContext()));
        row.setOnClickListener(v -> {
            Instances.setSelectedInstance(instance);
            Tools.backToMainMenu(requireActivity());
        });
        // Long press: edit or delete this instance.
        row.setOnLongClickListener(v -> {
            showMenu(v, instance);
            return true;
        });
        // Instance cards share the Material 3D press physics of the dashboard.
        Motion.press3D(row, 4f);
    }

    private void showMenu(View anchor, DisplayInstance instance) {
        if (mMenuWindow != null) mMenuWindow.dismiss();
        View content = LayoutInflater.from(requireContext()).inflate(R.layout.view_instance_menu, null);
        int width = dp(128);
        PopupWindow window = new PopupWindow(content, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setElevation(dp(8));
        content.findViewById(R.id.instance_menu_edit).setOnClickListener(v -> {
            window.dismiss();
            Instances.setSelectedInstance(instance);
            Bundle args = new Bundle();
            if (instance.getInstanceRoot() != null) {
                args.putString(InstanceManageFragment.ARG_INSTANCE_ROOT, instance.getInstanceRoot().getName());
            }
            Tools.swapFragment(requireActivity(), InstanceManageFragment.class,
                    InstanceManageFragment.TAG, args);
        });
        content.findViewById(R.id.instance_menu_delete).setOnClickListener(v -> {
            window.dismiss();
            Instances.setSelectedInstance(instance);
            String previousRoot = null;
            if (mInstances != null && mInstances.selectedIndex >= 0
                    && mInstances.selectedIndex < mInstances.list.size()) {
                DisplayInstance previous = mInstances.list.get(mInstances.selectedIndex);
                if (previous.getInstanceRoot() != null) {
                    previousRoot = previous.getInstanceRoot().getName();
                }
            }
            DeleteConfirmDialogFragment.newInstance(previousRoot)
                    .show(getChildFragmentManager(), DeleteConfirmDialogFragment.TAG);
        });
        window.setOnDismissListener(() -> mMenuWindow = null);
        mMenuWindow = window;
        window.showAsDropDown(anchor, dp(4), dp(2));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
