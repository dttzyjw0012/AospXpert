package com.yhc.aospxpert.modpacks.systemui;

import static de.robv.android.xposed.XposedBridge.log;
import static de.robv.android.xposed.XposedHelpers.findMethodExactIfExists;
import static de.robv.android.xposed.XposedHelpers.getAdditionalInstanceField;
import static de.robv.android.xposed.XposedHelpers.getObjectField;
import static de.robv.android.xposed.XposedHelpers.setAdditionalInstanceField;
import static de.robv.android.xposed.XposedHelpers.setObjectField;
import static com.yhc.aospxpert.modpacks.XPrefs.Xprefs;
import static com.yhc.aospxpert.modpacks.utils.toolkit.ObjectTools.isColorDark;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.yhc.aospxpert.modpacks.utils.SystemUtils;
import com.yhc.aospxpert.modpacks.Constants;
import com.yhc.aospxpert.modpacks.XPLauncher;
import com.yhc.aospxpert.modpacks.XposedModPack;
import com.yhc.aospxpert.modpacks.utils.batteryStyles.BatteryDrawable;
import com.yhc.aospxpert.modpacks.utils.batteryStyles.CircleBatteryDrawable;
import com.yhc.aospxpert.modpacks.utils.batteryStyles.CircleFilledBatteryDrawable;
import com.yhc.aospxpert.modpacks.utils.batteryStyles.HiddenBatteryDrawable;
import com.yhc.aospxpert.modpacks.utils.toolkit.ReflectedClass;

@SuppressWarnings("RedundantThrows")
public class BatteryStyleManager extends XposedModPack {
	public static final String listenPackage = Constants.SYSTEM_UI_PACKAGE;

	public static boolean customBatteryEnabled = false;
	private int frameColor;
	public static int mBatteryStyle = 1;
	public static boolean ShowPercent = false;
	public static int scaleFactor = 100;
	private static int BatteryIconOpacity = 100;
	private static boolean BatteryChargingAnimationEnabled = true;
	private final ArrayList<Object> batteryViews = new ArrayList<>();
	private static boolean mShouldScale = false;
	private static boolean BatteryPercentIndicateCharging = false;

	public BatteryStyleManager(Context context) {
		super(context);
	}

	public void updatePrefs(String... Key) {
		if (Xprefs == null) return;

		String BatteryStyleStr = Xprefs.getString("BatteryStyle", "0");
		scaleFactor = Xprefs.getSliderInt("BatteryIconScaleFactor", 50) * 2;
		int batteryStyle = Integer.parseInt(BatteryStyleStr);

		customBatteryEnabled = batteryStyle != 0;
		mShouldScale = mShouldScale || customBatteryEnabled || scaleFactor != 100;
		BatteryPercentIndicateCharging = Xprefs.getBoolean("BatteryPercentIndicateCharging", false);

		if (batteryStyle == 99) {
			scaleFactor = 0;
		}

		if (mBatteryStyle != batteryStyle) {
			mBatteryStyle = batteryStyle;
			for (Object view : batteryViews) //destroy old drawables and make new ones :D
			{
				ImageView mBatteryIconView = (ImageView) getObjectField(view, "mBatteryIconView");

				if (customBatteryEnabled) {
					BatteryDrawable newDrawable = getNewDrawable(mContext);
					mBatteryIconView.setImageDrawable(newDrawable);
					setAdditionalInstanceField(view, "mBatteryDrawable", newDrawable);
				} else {
					try {
						mBatteryIconView.setImageDrawable(
								(Drawable) getObjectField(
										view,
										"mDrawable"));
					} catch (Throwable ignored) { //PE+ !
						mBatteryIconView.setImageDrawable(
								(Drawable) getObjectField(
										view,
										"mThemedDrawable"));
					}
				}
			}
		}

		ShowPercent = Xprefs.getBoolean("BatteryShowPercent", false);
		BatteryChargingAnimationEnabled = Xprefs.getBoolean("BatteryChargingAnimationEnabled", true);

		BatteryIconOpacity = Xprefs.getSliderInt("BIconOpacity", 100);
		boolean BIconTransitColors = Xprefs.getBoolean("BIconTransitColors", false);
		boolean BIconColorful = Xprefs.getBoolean("BIconColorful", false);
		boolean BIconIndicateFastCharging = Xprefs.getBoolean("BIconindicateFastCharging", false);
		int batteryIconFastChargingColor = Xprefs.getInt("batteryIconFastChargingColor", Color.BLUE);
		int batteryChargingColor = Xprefs.getInt("batteryIconChargingColor", Color.GREEN);
		boolean BIconIndicateCharging = Xprefs.getBoolean("BIconindicateCharging", false);

		List<Float> batteryLevels = Xprefs.getSliderValues("BIconbatteryWarningRange", 0);

		int[] batteryColors = new int[]{
				Xprefs.getInt("BIconbatteryCriticalColor", Color.RED),
				Xprefs.getInt("BIconbatteryWarningColor", Color.YELLOW)};

		BatteryDrawable.setStaticColor(batteryLevels, batteryColors, BIconIndicateCharging, batteryChargingColor, BIconIndicateFastCharging, batteryIconFastChargingColor, BIconTransitColors, BIconColorful);

		refreshAllBatteryIcons(true);
		updateModernBatteries();
	}

	private void refreshAllBatteryIcons(boolean forcePercentageColor) {
		for (Object view : batteryViews) {
			updateBatteryViewValues((View) view, forcePercentageColor);
		}
	}

	private static void updateBatteryViewValues(View view, boolean forcePercentageColor) {
		setPercentViewColor(view, forcePercentageColor);

		ImageView mBatteryIconView = (ImageView) getObjectField(view, "mBatteryIconView");
		scale(mBatteryIconView);
		try {
			BatteryDrawable drawable = (BatteryDrawable) getAdditionalInstanceField(view, "mBatteryDrawable");
			drawable.setShowPercent(ShowPercent);
			drawable.setAlpha(Math.round(BatteryIconOpacity * 2.55f));
			drawable.setChargingAnimationEnabled(BatteryChargingAnimationEnabled);
			drawable.invalidateSelf();
		} catch (Throwable ignored) {
		} //it's probably the default battery. no action needed
	}

	@Override
	public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpParam) {
		BatteryDataProvider.registerInfoCallback(() -> refreshAllBatteryIcons(false));

		ReflectedClass ThemedBatteryDrawableClass = ReflectedClass.ofIfPossible("com.android.settingslib.graph.ThemedBatteryDrawable");
		ReflectedClass BatteryMeterViewClass = ReflectedClass.ofIfPossible("com.android.systemui.battery.BatteryMeterView");
		ReflectedClass CollapsedStatusBarFragmentClass = ReflectedClass.ofIfPossible("com.android.systemui.statusbar.phone.fragment.CollapsedStatusBarFragment");
		ReflectedClass HomeStatusBarViewBinderImplClass = ReflectedClass.ofIfPossible("com.android.systemui.statusbar.pipeline.shared.ui.binder.HomeStatusBarViewBinderImpl");

		//A17: BatteryMeterView.updateColors is gone (inlined). Colors are applied in onDarkChanged instead
		final boolean hasUpdateColors = BatteryMeterViewClass.getClazz() != null
				&& findMethodExactIfExists(BatteryMeterViewClass.getClazz(), "updateColors", int.class, int.class, int.class) != null;

		ThemedBatteryDrawableClass.afterConstruction().run(param -> {
			try {
				if (param.args[0] instanceof Context) {
					frameColor = (int) param.args[1];
				} else {
					frameColor = (int) param.args[0];
				}
			} catch (Throwable ignored) {
			}
		});

		View.OnAttachStateChangeListener listener = new View.OnAttachStateChangeListener() {
			@Override
			public void onViewAttachedToWindow(@NonNull View view) {
				try {
					batteryViews.add(view);
					updateBatteryViewValues(view, true);
				} catch (Throwable t) {
					log(t);
				}
			}

			@Override
			public void onViewDetachedFromWindow(@NonNull View v) {
				batteryViews.remove(v);
			}
		};


		BatteryMeterViewClass
				.afterConstruction()
				.run(param -> {
					((View) param.thisObject).addOnAttachStateChangeListener(listener);

					if (!customBatteryEnabled) return;

					try {
						ImageView mBatteryIconView = (ImageView) getObjectField(param.thisObject, "mBatteryIconView");

						BatteryDrawable mBatteryDrawable = getNewDrawable(mContext);
						setAdditionalInstanceField(param.thisObject, "mBatteryDrawable", mBatteryDrawable);

						mBatteryIconView.setImageDrawable(mBatteryDrawable);
						setObjectField(param.thisObject, "mBatteryIconView", mBatteryIconView);
					} catch (Throwable t) {
						log(t);
					}
				});

		if (!hasUpdateColors) { //A17
			BatteryMeterViewClass
					.after("onDarkChanged")
					.run(param -> {
						try {
							setPercentViewColor(param.thisObject);
							if (customBatteryEnabled) {
								BatteryDrawable mBatteryDrawable = (BatteryDrawable) getAdditionalInstanceField(param.thisObject, "mBatteryDrawable");
								if (mBatteryDrawable == null) return;
								int textColor = (int) getObjectField(param.thisObject, "mTextColor");
								mBatteryDrawable.setColors(textColor, getBackgroundColorFor(textColor), textColor);
							}
						} catch (Throwable ignored) {
						}
					});
		}

		//A17: the home statusbar battery is a compose view (UnifiedBattery) inside system_icons; no BatteryMeterView there
		//we put our own ImageView next to it and hide the stock one when a custom style is selected
		if (CollapsedStatusBarFragmentClass.getClazz() == null && HomeStatusBarViewBinderImplClass.getClazz() != null) {
			HomeStatusBarViewBinderImplClass
					.after("bind")
					.run(param -> {
						try {
							ViewGroup phoneStatusBarView = null;
							boolean defaultDisplay = true;
							for (Object arg : param.args) {
								if (arg instanceof Integer) {
									defaultDisplay = ((Integer) arg) == Display.DEFAULT_DISPLAY;
								} else if (arg instanceof ViewGroup && phoneStatusBarView == null) {
									phoneStatusBarView = (ViewGroup) arg;
								}
							}
							if (!defaultDisplay || phoneStatusBarView == null) return;

							@SuppressLint("DiscouragedApi")
							ViewGroup systemIcons = phoneStatusBarView.findViewById(mContext.getResources().getIdentifier("system_icons", "id", mContext.getPackageName()));
							if (systemIcons == null) return;

							View stockBattery = findComposeBatteryView(systemIcons);
							if (stockBattery == null) return; //not the compose battery layout. BatteryMeterView hooks above will handle it if present

							mStatusbarBatterySlot = new ModernBatterySlot(systemIcons, stockBattery, StatusbarMods::getCurrentClockColor);
							mStatusbarBatterySlot.update();
						} catch (Throwable t) {
							log(t);
						}
					});

			StatusbarMods.registerTextColorCallback(color -> {
				if (mStatusbarBatterySlot != null) mStatusbarBatterySlot.setColor(color);
			});
		}

		//A17: the expanded-shade header (ShadeHeaderController, view based) also shows a compose battery, added to
		//hover_system_icons_container in onInit (AOSP-checked; ids aapt2-checked). Tint follows the header clock text color.
		ReflectedClass.ofIfPossible("com.android.systemui.shade.ShadeHeaderController")
				.after("onInit")
				.run(param -> {
					try {
						View header = (View) getObjectField(param.thisObject, "mView");
						Resources res = mContext.getResources();
						@SuppressLint("DiscouragedApi")
						ViewGroup container = header.findViewById(res.getIdentifier("hover_system_icons_container", "id", mContext.getPackageName()));
						if (container == null) return;
						@SuppressLint("DiscouragedApi")
						View stockBattery = container.findViewById(res.getIdentifier("battery_meter_composable_view", "id", mContext.getPackageName()));
						if (stockBattery == null || stockBattery.getParent() != container) stockBattery = findComposeBatteryView(container);
						if (stockBattery == null) return;
						@SuppressLint("DiscouragedApi")
						View clock = header.findViewById(res.getIdentifier("clock", "id", mContext.getPackageName()));
						mShadeHeaderBatterySlot = new ModernBatterySlot(container, stockBattery,
								() -> clock instanceof TextView ? ((TextView) clock).getCurrentTextColor() : 0);
						mShadeHeaderBatterySlot.update();
					} catch (Throwable t) {
						log(t);
					}
				});

		//header text colour follows the shade theme; keep our icon in step
		ReflectedClass.ofIfPossible("com.android.systemui.shade.ShadeHeaderController")
				.after("updateColors$1")
				.run(param -> {
					if (mShadeHeaderBatterySlot != null) mShadeHeaderBatterySlot.update();
				});

		BatteryMeterViewClass
				.after("updateColors")
				.run(param -> {
					try {
						setPercentViewColor(param.thisObject);
						if (customBatteryEnabled) {
							BatteryDrawable mBatteryDrawable = (BatteryDrawable) getAdditionalInstanceField(param.thisObject, "mBatteryDrawable");
							if (mBatteryDrawable == null) return;
							mBatteryDrawable.setColors((int) param.args[0], (int) param.args[1], (int) param.args[2]);
						}
					} catch (Throwable ignored) {
					}
				});

		BatteryMeterViewClass
				.after("updatePercentText")
				.run(param -> setPercentViewColor(param.thisObject));
	}

	//region A17 compose-battery replacement
	/** A stock compose battery (UnifiedBattery) we hide and replace with our own ImageView when a custom style is selected. */
	private final class ModernBatterySlot {
		final ViewGroup container;
		final View stock;
		final java.util.function.IntSupplier colorSupplier; //returns 0 when unknown
		ImageView view = null;
		BatteryDrawable drawable = null;
		int style = -1;

		ModernBatterySlot(ViewGroup container, View stock, java.util.function.IntSupplier colorSupplier) {
			this.container = container;
			this.stock = stock;
			this.colorSupplier = colorSupplier;
		}

		void setColor(int color) {
			if (view == null) return;
			view.post(() -> {
				try {
					if (drawable != null) {
						drawable.setColors(color, getBackgroundColorFor(color), color);
						drawable.invalidateSelf();
					}
				} catch (Throwable ignored) {
				}
			});
		}

		void update() {
			container.post(() -> {
				try {
					if (customBatteryEnabled) {
						if (view == null) {
							view = new ImageView(mContext);
							LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
							lp.gravity = Gravity.CENTER_VERTICAL;
							view.setLayoutParams(lp);
							int index = container.indexOfChild(stock);
							container.addView(view, index < 0 ? container.getChildCount() : index + 1);
						}

						if (drawable == null || style != mBatteryStyle) {
							style = mBatteryStyle;
							drawable = getNewDrawable(mContext);
							view.setImageDrawable(drawable);
						}

						if (drawable != null) {
							int color = 0;
							try {
								color = colorSupplier.getAsInt();
							} catch (Throwable ignored) {
							}
							if (color == 0) color = Color.WHITE;
							drawable.setColors(color, getBackgroundColorFor(color), color);
							drawable.setShowPercent(ShowPercent);
							drawable.setAlpha(Math.round(BatteryIconOpacity * 2.55f));
							drawable.setChargingAnimationEnabled(BatteryChargingAnimationEnabled);
							drawable.invalidateSelf();
						}

						try {
							scale(view);
						} catch (Throwable ignored) {
						}
						view.setVisibility(View.VISIBLE);
						stock.setVisibility(View.GONE);
					} else {
						if (view != null) view.setVisibility(View.GONE);
						stock.setVisibility(View.VISIBLE);
					}
				} catch (Throwable t) {
					log(t);
					try { //never leave the user without a battery icon
						stock.setVisibility(View.VISIBLE);
						if (view != null) view.setVisibility(View.GONE);
					} catch (Throwable ignored) {
					}
				}
			});
		}
	}

	private ModernBatterySlot mStatusbarBatterySlot = null;
	private ModernBatterySlot mShadeHeaderBatterySlot = null;

	private static @Nullable View findComposeBatteryView(ViewGroup systemIcons) {
		for (int i = systemIcons.getChildCount() - 1; i >= 0; i--) {
			View child = systemIcons.getChildAt(i);
			String className = child.getClass().getName();
			if (className.endsWith("StatusIconContainer")) continue;
			if (className.endsWith("BatteryMeterView")) return null; //legacy battery view present
			if (className.endsWith(".ComposeView")) return child;
		}
		return null;
	}

	private static int getBackgroundColorFor(int color) {
		return (color & 0x00FFFFFF) | 0x4D000000; //~30% alpha of the foreground
	}

	private void updateModernBatteries() {
		if (mStatusbarBatterySlot != null) mStatusbarBatterySlot.update();
		if (mShadeHeaderBatterySlot != null) mShadeHeaderBatterySlot.update();
	}
	//endregion

	private static void setPercentViewColor(Object meterView) {
		setPercentViewColor(meterView, false);
	}

	private static void setPercentViewColor(Object meterView, boolean force) {
		if (BatteryPercentIndicateCharging || force) {
			TextView mBatteryPercentView = (TextView) getObjectField(meterView, "mBatteryPercentView");
			if (mBatteryPercentView != null) {
				int mTextColor = (int) getObjectField(meterView, "mTextColor");

				int color = BatteryPercentIndicateCharging && BatteryDataProvider.isCharging()
						? isColorDark(mTextColor)
						? 0xFF048800 //dark green
						: Color.GREEN
						: mTextColor;

				mBatteryPercentView.post(() -> mBatteryPercentView.setTextColor(color));
			}
		}
	}

	private BatteryDrawable getNewDrawable(Context context) {
		if (frameColor == 0) { //ThemedBatteryDrawable may never be constructed on A17
			frameColor = StatusbarMods.getCurrentClockColor() != 0 ? StatusbarMods.getCurrentClockColor() : Color.WHITE;
		}
		BatteryDrawable batteryDrawable = switch (mBatteryStyle) {
			case 1, 2 -> new CircleBatteryDrawable(context, frameColor, mBatteryStyle);
			case 3 -> new CircleFilledBatteryDrawable(context, frameColor);
			case 99 -> new HiddenBatteryDrawable();
			default -> null;
		};

		if (batteryDrawable != null) {
			batteryDrawable.setShowPercent(ShowPercent);
			batteryDrawable.setAlpha(Math.round(BatteryIconOpacity * 2.55f));

			batteryDrawable.invalidateSelf();
		}
		return batteryDrawable;
	}

	@SuppressLint("DiscouragedApi")
	public static void scale(ImageView mBatteryIconView) {
		if (mBatteryIconView == null || !mShouldScale) {
			return;
		}

		Context context = mBatteryIconView.getContext();
		Resources res = context.getResources();

		TypedValue typedValue = new TypedValue();

		res.getValue(res.getIdentifier("status_bar_icon_scale_factor", "dimen", context.getPackageName()), typedValue, true);
		float iconScaleFactor = typedValue.getFloat() * (scaleFactor / 100f);

		int height = Math.round(res.getDimensionPixelSize(SystemUtils.statusbarBatteryHeightResId(context)) * iconScaleFactor);
		int width = Math.round(res.getDimensionPixelSize(customBatteryEnabled ? SystemUtils.statusbarBatteryHeightResId(context) : SystemUtils.findResId(res, "dimen", context.getPackageName(), "status_bar_battery_icon_width", "status_bar_battery_unified_icon_width", "status_bar_icon_size")) * iconScaleFactor);

		mBatteryIconView.post(() -> {
			try {
			ViewGroup.LayoutParams scaledLayoutParams = mBatteryIconView.getLayoutParams();
			scaledLayoutParams.height = height;
			scaledLayoutParams.width = width;

			mBatteryIconView.setLayoutParams(scaledLayoutParams);
			} catch (Throwable t) {
				log(t);
			}
		});
	}

	@Override
	public boolean listensTo(String packageName) {
		return listenPackage.equals(packageName) && !XPLauncher.isChildProcess;
	}
}
