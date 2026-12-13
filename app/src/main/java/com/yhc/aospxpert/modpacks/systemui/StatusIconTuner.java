package com.yhc.aospxpert.modpacks.systemui;

import static de.robv.android.xposed.XposedHelpers.getObjectField;
import static com.yhc.aospxpert.modpacks.XPrefs.Xprefs;
import static com.yhc.aospxpert.modpacks.systemui.StatusbarMods.APP_SWITCH_SLOT;

import android.content.Context;
import android.util.ArraySet;
import android.view.View;

import java.util.ArrayList;
import java.util.Set;

import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.yhc.aospxpert.modpacks.Constants;
import com.yhc.aospxpert.modpacks.XPLauncher;
import com.yhc.aospxpert.modpacks.XposedModPack;
import com.yhc.aospxpert.modpacks.utils.toolkit.ReflectedClass;

public class StatusIconTuner extends XposedModPack {
	private static final String listenPackage = Constants.SYSTEM_UI_PACKAGE;

	private static Set<String> SBIgnoredIcons = new ArraySet<>();
	private static Set<String> KGIgnoredIcons = new ArraySet<>();
	private static Set<String> QSIgnoredIcons = new ArraySet<>();

	private Object mSBIconContainer, mQSIconContainer, mKGIconContainer;

	public StatusIconTuner(Context context) {
		super(context);
	}

	@Override
	public void updatePrefs(String... Key) {
		SBIgnoredIcons = Xprefs.getStringSet("SBIgnoredIcons", new ArraySet<>());
		KGIgnoredIcons = Xprefs.getStringSet("KGIgnoredIcons", new ArraySet<>());
		QSIgnoredIcons = Xprefs.getStringSet("QSIgnoredIcons", new ArraySet<>());

		KGIgnoredIcons.add(APP_SWITCH_SLOT); //we don't need it on keyguard

		setIgnoredIcons(mSBIconContainer, SBIgnoredIcons);
		setIgnoredIcons(mKGIconContainer, KGIgnoredIcons);
		setIgnoredIcons(mQSIconContainer, QSIgnoredIcons);
	}

	@Override
	public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpParam) throws Throwable {
		ReflectedClass IconManagerClass = ReflectedClass.ofIfPossible("com.android.systemui.statusbar.phone.ui.IconManager");
		if(IconManagerClass.getClazz() == null) //pre 15beta3
		{
			IconManagerClass = ReflectedClass.ofIfPossible("com.android.systemui.statusbar.phone.StatusBarIconController$IconManager");
		}
//		ReflectedClass StatusIconContainerClass = ReflectedClass.of("com.android.systemui.statusbar.phone.StatusIconContainer");

		//A17 shade header toggles carrier slots via add/removeIgnoredSlots while expanding; re-apply ours afterwards
		ReflectedClass.ofIfPossible("com.android.systemui.shade.ShadeHeaderController")
				.after("updateIgnoredSlots")
				.run(param -> setIgnoredIcons(mQSIconContainer, QSIgnoredIcons));

		IconManagerClass
				.beforeConstruction()
				.run(param -> {
					try {
						View iconContainer = (View) param.args[0];

						String id = mContext.getResources().getResourceName(((View) iconContainer.getParent().getParent()).getId()); //helps getting exception if it's in QS

						if (id.contains("status_bar_end_side_content")) //statusbar specific id
						{
							mSBIconContainer = iconContainer;
							setIgnoredIcons(iconContainer, SBIgnoredIcons);
						}
						else if(id.contains("shade_header_system_icons")) //QS specific id
						{
							mQSIconContainer = iconContainer;
							setIgnoredIcons(iconContainer, QSIgnoredIcons);
						}
						else if(id.contains("system_icons_container")) //KG specific id
						{
							mKGIconContainer = iconContainer;
							setIgnoredIcons(iconContainer, KGIgnoredIcons);
						}
					}
					catch (Throwable ignored){}
				});
	}

	private void setIgnoredIcons(Object container, Set<String> ignorableSlots){
		try
		{
			if (container == null) return;
			//A17 (and some earlier builds) use a HashSet here, older ones an ArrayList. Only touch the slots we added,
			//so SystemUI's own ignored slots (e.g. carrier icons in the shade header) stay intact.
			//noinspection unchecked
			java.util.Collection<String> ignoredSlots = (java.util.Collection<String>) getObjectField(container, "mIgnoredSlots");

			//noinspection unchecked
			Set<String> ours = (Set<String>) de.robv.android.xposed.XposedHelpers.getAdditionalInstanceField(container, "aospxpertIgnoredSlots");
			if (ours != null && ignorableSlots.containsAll(ours) && ignoredSlots.containsAll(ignorableSlots)) return; //already applied
			if (ours != null) ignoredSlots.removeAll(ours);

			Set<String> added = new java.util.HashSet<>();
			for (String slot : ignorableSlots) {
				if(!ignoredSlots.contains(slot))
				{
					ignoredSlots.add(slot);
					added.add(slot);
				}
			}
			de.robv.android.xposed.XposedHelpers.setAdditionalInstanceField(container, "aospxpertIgnoredSlots", added);

			((View)container).requestLayout();
		}
		catch (Throwable t){ //e.g. an immutable mIgnoredSlots: icon hiding would otherwise fail silently again
			de.robv.android.xposed.XposedBridge.log("AospXpert StatusIconTuner: setIgnoredIcons failed: " + t);
		}
	}

	@Override
	public boolean listensTo(String packageName) {
		return listenPackage.equals(packageName) && !XPLauncher.isChildProcess;
	}
}