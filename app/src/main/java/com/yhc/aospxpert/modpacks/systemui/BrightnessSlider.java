package com.yhc.aospxpert.modpacks.systemui;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static de.robv.android.xposed.XposedBridge.log;
import static de.robv.android.xposed.XposedHelpers.callMethod;
import static de.robv.android.xposed.XposedHelpers.callStaticMethod;
import static de.robv.android.xposed.XposedHelpers.getIntField;
import static de.robv.android.xposed.XposedHelpers.getAdditionalInstanceField;
import static de.robv.android.xposed.XposedHelpers.getObjectField;
import static de.robv.android.xposed.XposedHelpers.getStaticObjectField;
import static de.robv.android.xposed.XposedHelpers.setAdditionalInstanceField;
import static de.robv.android.xposed.XposedHelpers.setObjectField;
import static com.yhc.aospxpert.modpacks.XPrefs.Xprefs;
import static com.yhc.aospxpert.modpacks.utils.toolkit.ReflectionTools.findMethod;
import static com.yhc.aospxpert.modpacks.utils.toolkit.ReflectionTools.runDelayedOnMainThread;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.yhc.aospxpert.R;
import com.yhc.aospxpert.modpacks.Constants;
import com.yhc.aospxpert.modpacks.ResourceManager;
import com.yhc.aospxpert.modpacks.XPLauncher;
import com.yhc.aospxpert.modpacks.XposedModPack;
import com.yhc.aospxpert.modpacks.utils.SystemUtils;
import com.yhc.aospxpert.modpacks.utils.toolkit.ReflectedClass;

@SuppressWarnings({"RedundantThrows", "unchecked", "rawtypes"})
public class BrightnessSlider extends XposedModPack {
	private static final String listenPackage = Constants.SYSTEM_UI_PACKAGE;
	public static final String SCREEN_BRIGHTNESS_MODE_KEY = "screen_brightness_mode";

	private Object brightnessSliderFactory = null;
	private Object brightnessControllerFactory = null;

	private static boolean BrightnessSliderOnBottom = false;
	private static boolean BrightnessHookEnabled = true;
	private static boolean QQSBrightnessEnabled = false;
	private static boolean QSBrightnessDisabled = false;
	private static boolean QQSBrightnessSupported = true;
	private Object QQSPC;
	private static final String QS_SHOW_BRIGHTNESS = "qs_show_brightness";
	private Object mBrightnessMirrorController;
	private Object mTunerService;
	private Object QSPanelController;
	private final ArrayList<Integer> collectedFields = new ArrayList<>();
	private Object mBrightnessController;
	private Object mBrightnessMirrorHandler;
	private View QQSBrightnessSliderView;
	static ReflectedClass BrightnessControllerClass = null;
	static ReflectedClass DejankUtilsClass = null;
	private boolean duringSliderPlacement = false;
	private Object QQSBrightnessSliderController;
	private static boolean QSAutoBrightnessToggle = false;
	private final ArrayList<QSAutoBrightnessCallback> mQSAutoBrightnessCallbacks = new ArrayList<>();
	private long mLastAutoToggleClick = 0;
	private Object QSTV; //QS Tile View impl

	public BrightnessSlider(Context context) {
		super(context);
	}

	private void dataCollected(int id, ReflectedClass BrightnessMirrorHandlerClass) {
		if (!collectedFields.contains(id)) {
			collectedFields.add(id);
		}

		if (collectedFields.size() == 3) {
			new Thread(() -> {
				try {
					SystemUtils.threadSleep(5000);
					createQQSBrightness(BrightnessMirrorHandlerClass);
				} catch (Throwable ignored) {
				}
			}).start();
		}
	}


	@Override
	public void updatePrefs(String... Key) {

		BrightnessHookEnabled = Xprefs.getBoolean("BrightnessHookEnabled", true);
		QQSBrightnessEnabled = Xprefs.getBoolean("QQSBrightnessEnabled", false);
		QSBrightnessDisabled = Xprefs.getBoolean("QSBrightnessDisabled", false);
		BrightnessSliderOnBottom = Xprefs.getBoolean("BrightnessSlierOnBottom", false);
		QQSBrightnessSupported = Xprefs.getBoolean("QQSBrightnessSupported", true);
		QSAutoBrightnessToggle = Xprefs.getBoolean("QSAutoBrightnessToggle", false);

		if (QSBrightnessDisabled) QQSBrightnessEnabled = false; //if there's no slider, then .......

		if (Key.length > 0) {
			switch (Key[0]) {
				case "QQSBrightnessEnabled":
				case "QSBrightnessDisabled":
				case "BrightnessSlierOnBottom":
					setQSVisibility();
					setQQSVisibility();
					applyComposeBrightnessVisibility();
					bumpComposePrefEpoch();
					break;
			}
		}

		mQSAutoBrightnessCallbacks.forEach(QSAutoBrightnessCallback::onSettingsChanged);
	}

	@Override
	public boolean listensTo(String packageName) {
		return listenPackage.equals(packageName) && !XPLauncher.isChildProcess;
	}

	@SuppressLint("DiscouragedApi")
	@Override
	public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpParam) throws Throwable {
		if (!BrightnessHookEnabled || !listenPackage.equals(lpParam.packageName)) //master switch
			return;

		//View-based QS classes: absent on pure-Compose QS builds (AOSP 17). Motorola A17 keeps them. ofIfPossible makes hooks no-ops if missing
		ReflectedClass QSPanelControllerClass = ReflectedClass.ofIfPossible("com.android.systemui.qs.QSPanelController");
		ReflectedClass BrightnessMirrorHandlerClass = ReflectedClass.ofIfPossible("com.android.systemui.settings.brightness.BrightnessMirrorHandler");
		ReflectedClass QuickQSPanelControllerClass = ReflectedClass.ofIfPossible("com.android.systemui.qs.QuickQSPanelController");
		ReflectedClass QSPanelControllerBaseClass = ReflectedClass.ofIfPossible("com.android.systemui.qs.QSPanelControllerBase");
		ReflectedClass CentralSurfacesImplClass = ReflectedClass.ofIfPossible("com.android.systemui.statusbar.phone.CentralSurfacesImpl");
		ReflectedClass QSPanelClass = ReflectedClass.ofIfPossible("com.android.systemui.qs.QSPanel");
		ReflectedClass BrightnessSliderControllerClass = ReflectedClass.ofIfPossible("com.android.systemui.settings.brightness.BrightnessSliderController");
		ReflectedClass BrightnessSliderViewClass = ReflectedClass.ofIfPossible("com.android.systemui.settings.brightness.BrightnessSliderView");
		ReflectedClass QSTileViewImplClass = ReflectedClass.ofIfPossible("com.android.systemui.qs.tileimpl.QSTileViewImpl");

		//Compose QQS brightness: QuickQuickSettingsLayout(tiles, media, mediaInRow, Composer, $changed) has no brightness slot.
		//When enabled, render QuickSettingsLayout(brightness, tiles, media, ...) at the same call site instead, with a brightness
		//lambda that calls BrightnessSliderContainer on the captured QuickSettingsContainerViewModel's brightnessSliderViewModel.
		ReflectedClass QSFragmentComposeKtClass = ReflectedClass.ofIfPossible("com.android.systemui.qs.composefragment.QSFragmentComposeKt");
		QSFragmentComposeKtClass
				.before("QuickQuickSettingsLayout")
				.run(param -> {
					try {
						logOnce("QQS layout hook called: QQSBrightnessEnabled=" + QQSBrightnessEnabled + " QSBrightnessDisabled=" + QSBrightnessDisabled + " args=" + param.args.length + " mediaInRow=" + (param.args.length > 2 ? param.args[2] : "?"));
						if (mComposePrefEpochState == null && param.args.length > 0) captureComposeContainerViewModel(param.args[0]);
						readComposePrefEpoch();
						if (!QQSBrightnessEnabled || QSBrightnessDisabled) return;
						if (param.args.length != 5 || !(param.args[2] instanceof Boolean) || (Boolean) param.args[2]) return; //media in row: keep stock
						captureComposeContainerViewModel(param.args[0]);
						Object brightness = getComposeQQSBrightnessLambda();
						if (brightness == null) {
							logOnce("QQS brightness: no QuickSettingsContainerViewModel/brightness VM found");
							return;
						}
						logOnce("QQS brightness: compose hook active");

						Method qsLayout = findComposeQSLayoutMethod(QSFragmentComposeKtClass.getClazz());
						if (qsLayout == null) return;

						//A failure mid-composition corrupts the composer and crashes SystemUI later, so it can't be caught.
						//Persist a marker around the first attempt; if SystemUI dies before clearing it, never try again.
						if (!mComposeQQSVerified) {
							if (QQS_COMPOSE_ATTEMPT.equals(Xprefs.getString(QQS_COMPOSE_PENDING_KEY, ""))) {
								logOnce("QQS brightness: disabled — a previous attempt crashed SystemUI: " + Xprefs.getString(QQS_COMPOSE_ERROR_KEY, "?"));
								return;
							}
							//commit, not apply: the marker must be on disk before the call that may kill SystemUI
							if (!Xprefs.edit().putString(QQS_COMPOSE_PENDING_KEY, QQS_COMPOSE_ATTEMPT).commit()) {
								logOnce("QQS brightness: skipped — could not persist the crash marker");
								return;
							}
						}
						qsLayout.invoke(null, brightness, param.args[0], param.args[1], false, param.args[3], 0);
						param.setResult(null);
						if (!mComposeQQSVerified) {
							mComposeQQSVerified = true;
							Xprefs.edit().putString(QQS_COMPOSE_PENDING_KEY, "").commit();
						}
					} catch (Throwable t) {
						log("AospXpert BrightnessSlider: compose QQS brightness failed:");
						log(t);
						//persisted because logcat often rotates before it can be captured; read from the app's shared_prefs
						try {
							Xprefs.edit().putString(QQS_COMPOSE_ERROR_KEY, describeCauses(t)).commit();
						} catch (Throwable ignored) {}
					}
				});

		//Compose QS: QuickSettingsLayout(brightness, tiles, media, mediaInRow, Composer, $changed) draws brightness, tiles, media
		//in a Column. Swapping the first two lambdas puts the slider under the tiles. $changed=0 ("unknown") makes Compose
		//re-compare the swapped params instead of trusting per-param stability bits. Skipped when media sits in a row with tiles.
		ReflectedClass.ofIfPossible("com.android.systemui.qs.composefragment.QSFragmentComposeKt")
				.before("QuickSettingsLayout")
				.run(param -> {
					try {
						captureComposeContainerViewModel(param.args.length > 1 ? param.args[1] : null);
						readComposePrefEpoch();
						if (!BrightnessSliderOnBottom || QSBrightnessDisabled) return;
						if (param.args.length != 6 || !(param.args[3] instanceof Boolean) || (Boolean) param.args[3]) return;
						Object brightness = param.args[0];
						param.args[0] = param.args[1];
						param.args[1] = brightness;
						param.args[5] = 0;
					} catch (Throwable t) {
						log("AospXpert BrightnessSlider: compose bottom placement failed: " + t);
					}
				});

		//Compose QS (A17; Motorola "classic" style): slider visibility is a hydrated Compose state read inline from
		//QuickSettingsContainerViewModel.isBrightnessSliderVisible$delegate.$internalState, so swap that state object
		ReflectedClass.ofIfPossible("com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel")
				.afterConstruction()
				.run(param -> {
					try {
						mComposeContainerViewModels.add(param.thisObject);
						mLatestComposeContainerVM = new java.lang.ref.WeakReference<>(param.thisObject);
						applyComposeBrightnessVisibility(param.thisObject);
					} catch (Throwable t) {
						log("AospXpert BrightnessSlider: compose visibility hook failed: " + t);
					}
				});

		QSTileViewImplClass
				.afterConstruction()
				.run(param -> QSTV = param.thisObject);

		DejankUtilsClass = ReflectedClass.ofIfPossible("com.android.systemui.DejankUtils");
		BrightnessControllerClass = ReflectedClass.ofIfPossible("com.android.systemui.settings.brightness.BrightnessController");

		BrightnessSliderViewClass
				.before("dispatchTouchEvent")
				.run(param -> {
					if (param.thisObject.equals(QQSBrightnessSliderView)) {
						callMethod(QQSBrightnessSliderController, "mirrorTouchEvent", param.args[0]);
					}
				});

		QSPanelClass
				.after("switchToParent")
				.run(param -> { //mitigating iconify ruining our slider placement. No other reason
					try {
						setQSVisibility();
						setQQSVisibility();
					}
					catch (Throwable ignored){}
				});

		BrightnessSliderViewClass
				.after("onFinishInflate")
				.run(param -> {
					View slider = (View) getObjectField(param.thisObject, "mSlider");

					runDelayedOnMainThread(slider, 500, () -> {
						try {
							Resources res = mContext.getResources();

							slider.post(() -> {
							try { //runs outside the hook: an exception here would crash SystemUI
								//resolve resources before touching the hierarchy, so a failure can't leave the slider detached
								@SuppressLint("DiscouragedApi")
								int toggleSize = res.getDimensionPixelSize(res.getIdentifier("brightness_mirror_height", "dimen", mContext.getPackageName()));
								@SuppressLint("DiscouragedApi")
								int toggleMargin = res.getDimensionPixelSize(res.getIdentifier("qs_tile_margin_horizontal", "dimen", mContext.getPackageName()));

								if (!(slider.getParent() instanceof FrameLayout parent)) return;
								parent.removeView(slider);

								LinearLayout innerLayout = new LinearLayout(mContext);
								LinearLayout.LayoutParams innerLayoutParams = new LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
								innerLayout.setLayoutParams(innerLayoutParams);

								parent.addView(innerLayout);

								View toggleView = new View(mContext);
								LinearLayout.LayoutParams toggleViewParams = new LinearLayout.LayoutParams(toggleSize, toggleSize);
								toggleViewParams.weight = 0;
								toggleViewParams.setMarginStart(toggleMargin);
								toggleView.setLayoutParams(toggleViewParams);

								toggleView.setOnClickListener(v -> {
									try {
									if (SystemClock.uptimeMillis() > mLastAutoToggleClick + 500) { //falsing prevention
										mLastAutoToggleClick = SystemClock.uptimeMillis();
										toggleAutoBrightness();
									}
									} catch (Throwable t) {
										log(t);
									}
								});

								innerLayout.addView(slider);
								innerLayout.addView(toggleView);

								LinearLayout.LayoutParams sliderParams = ((LinearLayout.LayoutParams) slider.getLayoutParams());
								sliderParams.weight = 100;
								sliderParams.width = 1;

								setAutoBrightnessVisibility(toggleView);
								setAutoBrightnessIcon(toggleView);

								mContext.getContentResolver().registerContentObserver(Settings.System.getUriFor("screen_brightness_mode"), false, new ContentObserver(new Handler(mContext.getMainLooper())) {
									@Override
									public void onChange(boolean selfChange) {
										try {
											setAutoBrightnessIcon(toggleView);
										} catch (Throwable t) {
											log(t);
										}
									}
								});

								mQSAutoBrightnessCallbacks.add(() -> {
									try {
										setAutoBrightnessVisibility(toggleView);
									} catch (Throwable t) {
										log(t);
									}
								});
							} catch (Throwable t) {
								log("BrightnessSlider: auto-brightness toggle placement failed: " + t);
							}
							});
						} catch (Throwable ignored) {
						}
					});
				});

		BrightnessSliderControllerClass
				.before("onViewDetached")
				.run(param -> {
					if (duringSliderPlacement) //we're re-locating the slider. Don't remove the listeners
						param.setResult(null);
				});

		CentralSurfacesImplClass
				.afterConstruction()
				.run(param -> new Thread(() -> {
					try {
						while (mBrightnessMirrorController == null) {
							SystemUtils.threadSleep(500);
							mBrightnessMirrorController = getObjectField(param.thisObject, "mBrightnessMirrorController");
						}
						dataCollected(2, BrightnessMirrorHandlerClass);
					} catch (Throwable ignored) {
					}
				}).start());

		ReflectedClass.ReflectionConsumer brightnessMarginHook = param -> {
			setSliderMargins((View) getObjectField(param.thisObject, "mBrightnessView"));
			param.setResult(null);
		};

		QSPanelClass
				.before("setBrightnessViewMargin")
				.run(brightnessMarginHook);

		QSPanelClass //A17 (R8-renamed)
				.before("setBrightnessViewMargin$1")
				.run(brightnessMarginHook);

		QSPanelControllerBaseClass
				.after("setTiles")
				.run(param -> {
					setQSVisibility();
					setQQSVisibility();
				});


		QSPanelControllerClass
				.afterConstruction()
				.run(param -> {
					QSPanelController = param.thisObject;

					try {
						brightnessControllerFactory = getObjectField(param.thisObject, "mBrightnessControllerFactory");
						brightnessSliderFactory = getObjectField(param.thisObject, "mBrightnessSliderControllerFactory");
					} catch (Throwable ignored) {}
					if (brightnessControllerFactory == null || brightnessSliderFactory == null) {
						try { //fields stripped by R8 on some builds: fall back to constructor positions
							brightnessControllerFactory = param.args[11];
							brightnessSliderFactory = param.args[12];
						} catch (Throwable ignored) {}
					}
					mTunerService = getObjectField(param.thisObject, "mTunerService");

					dataCollected(0, BrightnessMirrorHandlerClass);

					setQSVisibility();
				});

		QuickQSPanelControllerClass
				.afterConstruction()
				.run(param -> {

				});

		QuickQSPanelControllerClass
				.after("onInit")
				.run(param -> {
					QQSPC = param.thisObject;

					dataCollected(1, BrightnessMirrorHandlerClass);
				});

		QuickQSPanelControllerClass
				.before("onViewAttached")
				.run(param -> {
					if (mBrightnessMirrorHandler != null) {
						try {
							callMethod(mBrightnessMirrorHandler, "onQsPanelDettached");
						} catch (Throwable ignored) { //A17: method stripped. do what it did
							try {
								Object mirrorController = getObjectField(mBrightnessMirrorHandler, "mirrorController");
								if (mirrorController != null) {
									callMethod(mirrorController, "removeCallback", getObjectField(mBrightnessMirrorHandler, "brightnessMirrorListener"));
								}
							} catch (Throwable ignored1) {}
						}
					}
					if (mBrightnessController != null) {
						try {
							callMethod(mBrightnessController, "unregisterCallbacks");
						} catch (Throwable ignored) {}
					}
				});
	}

	private void setAutoBrightnessVisibility(View toggleView) {
		toggleView.setVisibility(
				QSAutoBrightnessToggle
						? View.VISIBLE
						: View.GONE);
	}

	private void toggleAutoBrightness() {
		setAutoBrightness(!isAutoBrightnessEnabled());
	}

	private void setAutoBrightnessIcon(View brightnessToggle) {
		try { //also called from a ContentObserver, outside any hook
			setAutoBrightnessIconInternal(brightnessToggle);
		} catch (Throwable ignored) {}
	}

	private void setAutoBrightnessIconInternal(View brightnessToggle) {
		boolean enabled = isAutoBrightnessEnabled();

		OvalShape backgroundShape = new OvalShape();
		ShapeDrawable backgroundDrawable = new ShapeDrawable(backgroundShape);

		backgroundDrawable.setTint(getBTBackgroundColor(enabled));

		Drawable iconDrawable = ResourcesCompat.getDrawable(
				ResourceManager.modRes,
				enabled
						? R.drawable.ic_brightness_auto
						: R.drawable.ic_brightness_manual,
				mContext.getTheme());

		//noinspection DataFlowIssue
		iconDrawable.setTint(getBTIconColor(enabled));

		LayerDrawable toggleDrawable = new LayerDrawable(new Drawable[]{backgroundDrawable, iconDrawable});

		brightnessToggle.setBackground(toggleDrawable);
	}

	public int getBTIconColor(boolean enabled) {
		if (QSTV == null) return 0;

		if (enabled)
			return getIntField(QSTV, "colorLabelActive");

		return getIntField(QSTV, "colorLabelInactive");
	}

	public int getBTBackgroundColor(boolean enabled) {
		if (QSTV == null) return 0;

		if (enabled)
			return getIntField(QSTV, "colorActive");

		return getIntField(QSTV, "colorInactive");
	}

	private boolean isAutoBrightnessEnabled() {
		return Settings.System.getInt(mContext.getContentResolver(), SCREEN_BRIGHTNESS_MODE_KEY, 0) == 1;
	}

	private void setAutoBrightness(boolean enabled) {
		Settings.System.putInt(mContext.getContentResolver(), SCREEN_BRIGHTNESS_MODE_KEY, enabled ? 1 : 0);
	}

	//swapping top and bottom margins of slider
	@SuppressLint("DiscouragedApi")
	private void setSliderMargins(View slider) {
		if (slider != null) {
			Resources res = mContext.getResources();
			ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) slider.getLayoutParams();

			int offset = 0;
			try {
				offset = res.getDimensionPixelSize(
						res.getIdentifier("rounded_slider_boundary_offset", "dimen", mContext.getPackageName()));
			} catch (Throwable ignored) {/*It's older than 15 then*/}

			int top = res.getDimensionPixelSize(
					res.getIdentifier("qs_brightness_margin_top", "dimen", mContext.getPackageName()))
					- offset;
			int bottom = res.getDimensionPixelSize(
					res.getIdentifier("qs_brightness_margin_bottom", "dimen", mContext.getPackageName()))
					- offset;

			lp.topMargin = (BrightnessSliderOnBottom)
					? bottom
					: top;
			lp.bottomMargin = (BrightnessSliderOnBottom)
					? top
					: bottom;
			slider.setLayoutParams(lp);
		}
	}

	private void setBrightnessView(ViewGroup QSPanelView, @NonNull View brightnessView, boolean isQQS) { //Classloader can't find the method by reflection
		View mBrightnessView = (View) getObjectField(QSPanelView, "mBrightnessView");
		duringSliderPlacement = true;

		if (mBrightnessView != null) {
			QSPanelView.removeView(mBrightnessView);
			setObjectField(QSPanelView, "mMovableContentStartIndex", getIntField(QSPanelView, "mMovableContentStartIndex") - 1);
		}
		try {
			((ViewGroup) brightnessView.getParent()).removeView(brightnessView);
		} catch (Throwable ignored) {
		}

		QSPanelView.addView(brightnessView, BrightnessSliderOnBottom
				? isQQS
				? 2
				: 1
				: 0);

		setObjectField(QSPanelView, "mBrightnessView", brightnessView);

		setSliderMargins(brightnessView);

		setObjectField(QSPanelView, "mMovableContentStartIndex", getIntField(QSPanelView, "mMovableContentStartIndex") + 1);
		duringSliderPlacement = false;
	}

	private final Set<Object> mComposeContainerViewModels = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
	//the set above is unordered and keeps destroyed VMs until GC; this is the one seen last (in the current layout call)
	private java.lang.ref.WeakReference<Object> mLatestComposeContainerVM = new java.lang.ref.WeakReference<>(null);
	private static final String COMPOSE_ORIG_STATE = "AospXpertOrigBrightnessState";
	private static final String COMPOSE_HIDDEN_STATE = "AospXpertHiddenBrightnessState";

	private void applyComposeBrightnessVisibility() {
		for (Object vm : mComposeContainerViewModels.toArray()) {
			applyComposeBrightnessVisibility(vm);
		}
	}

	private void applyComposeBrightnessVisibility(Object containerViewModel) {
		try {
			Object delegate = getObjectField(containerViewModel, "isBrightnessSliderVisible$delegate");
			Object origState = getAdditionalInstanceField(delegate, COMPOSE_ORIG_STATE);
			if (origState == null) {
				origState = getObjectField(delegate, "$internalState");
				setAdditionalInstanceField(delegate, COMPOSE_ORIG_STATE, origState);
			}

			if (QSBrightnessDisabled) {
				Object hiddenState = getAdditionalInstanceField(delegate, COMPOSE_HIDDEN_STATE);
				if (hiddenState == null) {
					Class<?> policyClass = ReflectedClass.of("androidx.compose.runtime.SnapshotMutationPolicy").getClazz();
					hiddenState = origState.getClass()
							.getConstructor(Object.class, policyClass)
							.newInstance(Boolean.FALSE, findMutationPolicy(origState, policyClass));
					setAdditionalInstanceField(delegate, COMPOSE_HIDDEN_STATE, hiddenState);
				}
				setObjectField(delegate, "$internalState", hiddenState);
			} else {
				setObjectField(delegate, "$internalState", origState);
			}
		} catch (Throwable t) {
			log("AospXpert BrightnessSlider: compose visibility failed: " + t);
		}
	}

	/*
	 * Prefs are read inside our layout hooks, but Compose only re-runs them when a state they read changes. Reading this
	 * state from the hooks subscribes the calling recompose scope (the QQS/QS element), so bumping it on a pref change
	 * makes those layouts recompose immediately — and also re-reads the swapped brightness-visibility state.
	 */
	private Object mComposePrefEpochState = null;

	private void readComposePrefEpoch() {
		try {
			if (mComposePrefEpochState == null) {
				for (Object vm : mComposeContainerViewModels.toArray()) {
					Object delegate = getObjectField(vm, "isBrightnessSliderVisible$delegate");
					Object state = getAdditionalInstanceField(delegate, COMPOSE_ORIG_STATE);
					if (state == null) state = getObjectField(delegate, "$internalState");
					Class<?> policyClass = state.getClass().getClassLoader().loadClass("androidx.compose.runtime.SnapshotMutationPolicy");
					mComposePrefEpochState = state.getClass()
							.getConstructor(Object.class, policyClass)
							.newInstance(0, findMutationPolicy(state, policyClass));
					break;
				}
			}
			if (mComposePrefEpochState != null) callMethod(mComposePrefEpochState, "getValue");
		} catch (Throwable t) {
			logOnce("pref epoch read failed: " + t);
		}
	}

	private void bumpComposePrefEpoch() {
		final Object state = mComposePrefEpochState;
		if (state == null) return;
		new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
			try {
				callMethod(state, "setValue", ((Integer) callMethod(state, "getValue")) + 1);
			} catch (Throwable t) {
				log("AospXpert BrightnessSlider: pref epoch bump failed: " + t);
			}
		});
	}

	private final Set<String> mLoggedOnce = new ArraySet<>();

	private void logOnce(String msg) {
		if (mLoggedOnce.add(msg)) log("AospXpert BrightnessSlider: " + msg);
	}

	/**
	 * Hooks can install after SystemUI already built its QS view models, so construction hooks may miss them.
	 * Composable lambdas passed into the QS layouts capture the fragment view model; find its containerViewModel
	 * by walking captured fields (through ComposableLambdaImpl._block etc.).
	 */
	private void captureComposeContainerViewModel(Object lambda) {
		try {
			Object containerVM = findContainerViewModel(lambda, 0, new java.util.IdentityHashMap<>());
			if (containerVM == null) return;
			if (mLatestComposeContainerVM.get() != containerVM) mLatestComposeContainerVM = new java.lang.ref.WeakReference<>(containerVM);
			if (mComposeContainerViewModels.add(containerVM)) {
				applyComposeBrightnessVisibility(containerVM);
			}
		} catch (Throwable t) {
			logOnce("capture failed: " + t);
		}
	}

	private static final String CONTAINER_VM_CLASS = "com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel";

	private static Object findContainerViewModel(Object obj, int depth, java.util.IdentityHashMap<Object, Boolean> seen) throws IllegalAccessException {
		if (obj == null || depth > 4 || seen.put(obj, Boolean.TRUE) != null) return null;
		Class<?> cls = obj.getClass();
		if (CONTAINER_VM_CLASS.equals(cls.getName())) return obj;
		String name = cls.getName();
		if (cls.isPrimitive() || cls.isArray() || name.startsWith("java.") || name.startsWith("android.") || obj instanceof View) return null;
		for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
			for (java.lang.reflect.Field f : c.getDeclaredFields()) {
				if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
				f.setAccessible(true);
				Object found = findContainerViewModel(f.get(obj), depth + 1, seen);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static final String QQS_COMPOSE_PENDING_KEY = "AospXpertQQSComposeBrightnessAttempt";
	private static final String QQS_COMPOSE_ERROR_KEY = "AospXpertQQSComposeBrightnessError";
	//bump when the compose QQS call changes, so a build that may fix a previous crash gets one new attempt
	private static final String QQS_COMPOSE_ATTEMPT = "build11";
	private boolean mComposeQQSVerified = false;
	private Method mComposeQSLayoutMethod = null;
	private Object mComposeQQSBrightnessLambda = null;
	private Object mComposeQQSBrightnessVM = null;

	private Method findComposeQSLayoutMethod(Class<?> qsFragmentComposeKt) {
		if (mComposeQSLayoutMethod == null && qsFragmentComposeKt != null) {
			for (Method m : qsFragmentComposeKt.getDeclaredMethods()) {
				if (m.getName().equals("QuickSettingsLayout") && m.getParameterCount() == 6) {
					m.setAccessible(true);
					mComposeQSLayoutMethod = m;
					break;
				}
			}
		}
		return mComposeQSLayoutMethod;
	}

	/** A SystemUI-classloader Function2(Composer, Int) that composes the stock brightness slider; null if not available yet. */
	private Object getComposeQQSBrightnessLambda() throws Throwable {
		Object containerVM = mLatestComposeContainerVM.get();
		if (containerVM == null) return null;
		Object brightnessVM = getObjectField(containerVM, "brightnessSliderViewModel");
		if (brightnessVM == null) return null;
		if (brightnessVM == mComposeQQSBrightnessVM && mComposeQQSBrightnessLambda != null) return mComposeQQSBrightnessLambda;

		ClassLoader cl = brightnessVM.getClass().getClassLoader();
		Class<?> function2 = cl.loadClass("kotlin.jvm.functions.Function2");
		Object unit = getStaticObjectField(cl.loadClass("kotlin.Unit"), "INSTANCE");
		Class<?> sliderKt = cl.loadClass("com.android.systemui.brightness.ui.compose.BrightnessSliderKt");
		Method container = null;
		for (Method m : sliderKt.getDeclaredMethods()) {
			if (m.getName().equals("BrightnessSliderContainer") && m.getParameterCount() == 7) {
				container = m;
				break;
			}
		}
		if (container == null) return null;
		container.setAccessible(true);

		//same colors the expanded panel uses: idle = Transparent, mirror = shade_panel_fallback (Compose Color packs sRGB argb in the high 32 bits)
		int mirrorArgb = mContext.getColor(mContext.getResources().getIdentifier("shade_panel_fallback", "color", mContext.getPackageName()));
		Object containerColors = cl.loadClass("com.android.systemui.brightness.ui.compose.ContainerColors")
				.getDeclaredConstructor(long.class, long.class)
				.newInstance(0L, (mirrorArgb & 0xFFFFFFFFL) << 32);

		//pass every parameter explicitly: R8 dropped the modifier default from BrightnessSliderContainer (its only caller passes
		//one), so a null modifier with the $default bit set NPEs mid-composition (dex-checked, device-observed)
		Object modifier = getStaticObjectField(cl.loadClass("androidx.compose.ui.Modifier"), "Companion");
		Object dimensions = getStaticObjectField(cl.loadClass("com.android.systemui.brightness.ui.compose.BrightnessSliderDimensions"), "Default");
		if (modifier == null || dimensions == null) return null;

		final Method containerMethod = container;
		final Object vm = brightnessVM;
		mComposeQQSBrightnessLambda = java.lang.reflect.Proxy.newProxyInstance(cl, new Class<?>[]{function2}, (proxy, method, args) -> {
			switch (method.getName()) {
				case "invoke":
					//BrightnessSliderContainer(vm, modifier, colors, dimensions, composer, $changed=0, $default=0)
					containerMethod.invoke(null, vm, modifier, containerColors, dimensions, args[0], 0, 0);
					return unit;
				case "equals":
					return proxy == args[0];
				case "hashCode":
					return System.identityHashCode(proxy);
				case "toString":
					return "AospXpertQQSBrightness";
			}
			return null;
		});
		mComposeQQSBrightnessVM = brightnessVM;
		return mComposeQQSBrightnessLambda;
	}

	/** Cause chain, innermost first, each with its top frames (outer frames are just the composition stack). */
	private static String describeCauses(Throwable t) {
		java.util.List<Throwable> chain = new java.util.ArrayList<>();
		for (Throwable c = t; c != null && chain.size() < 10 && !chain.contains(c); c = c.getCause()) chain.add(c);
		StringBuilder sb = new StringBuilder();
		for (int i = chain.size() - 1; i >= 0; i--) {
			Throwable c = chain.get(i);
			sb.append(c).append('\n');
			StackTraceElement[] st = c.getStackTrace();
			for (int j = 0; j < Math.min(st.length, 25); j++) sb.append("  at ").append(st[j]).append('\n');
			for (Throwable sup : c.getSuppressed()) sb.append("  suppressed: ").append(sup).append('\n');
		}
		return sb.length() > 12000 ? sb.substring(0, 12000) : sb.toString();
	}

	private static Object findMutationPolicy(Object state, Class<?> policyClass) throws IllegalAccessException {
		for (Class<?> c = state.getClass(); c != null; c = c.getSuperclass()) {
			for (java.lang.reflect.Field f : c.getDeclaredFields()) {
				if (policyClass.isAssignableFrom(f.getType())) {
					f.setAccessible(true);
					return f.get(state);
				}
			}
		}
		throw new IllegalStateException("no SnapshotMutationPolicy field");
	}

	private void setQSVisibility() {
		try {
			ViewGroup mView = (ViewGroup) getObjectField(QSPanelController, "mView");
			mView.post(() -> {
				try {
				View mBrightnessView = (View) getObjectField(mView, "mBrightnessView");
				try {
					if (QSBrightnessDisabled) {
						mView.removeView(mBrightnessView);
					} else {
						setBrightnessView(mView, mBrightnessView, false);
					}
				} catch (Exception ignored) {
				}
				} catch (Throwable t) {
					log(t);
				}
			});
		} catch (Throwable ignored) {
		}

	}

	private void setQQSVisibility() {
		if (mBrightnessMirrorHandler == null) return; //Brightness slider isn't made
		ViewGroup QuickQSPanel = (ViewGroup) getObjectField(QQSPC, "mView");

		if (QuickQSPanel == null || QQSBrightnessSliderView == null) return;
		QuickQSPanel.post(() -> {
			try {
				if (QQSBrightnessEnabled) {
					setBrightnessView(QuickQSPanel, QQSBrightnessSliderView, true);
				} else {
					((ViewGroup) QQSBrightnessSliderView.getParent()).removeView(QQSBrightnessSliderView);
				}
			} catch (Throwable ignored) {
			}
		});
	}

	private void createQQSBrightness(ReflectedClass BrightnessMirrorHandlerClass) throws Throwable {
		ViewGroup quickQSPanel = (ViewGroup) getObjectField(QQSPC, "mView");

		quickQSPanel.post(() -> {
			try { //don't crash systemUI if failed
				View mView = (View) getObjectField(QSPanelController, "mView"); //ViewController#getContext
				QQSBrightnessSliderController = callMethod(brightnessSliderFactory, "create", mView.getContext(), quickQSPanel);

				QQSBrightnessSliderView = (View) getObjectField(QQSBrightnessSliderController, "mView");

				if (!makeBrightnessController(QQSBrightnessSliderController)) {
					return;
				}

				try {
					mBrightnessMirrorHandler = BrightnessMirrorHandlerClass.getClazz().getConstructors()[0].newInstance(mBrightnessController);
				} catch (Throwable ignored) {
				}

				addTunable(mTunerService, quickQSPanel, QS_SHOW_BRIGHTNESS);
				setController(mBrightnessMirrorHandler, mBrightnessMirrorController);
				registerCallbacks(mBrightnessController);
//			dumpClass(QQSBrightnessSliderController.getClass());

				findMethod(QQSBrightnessSliderController.getClass(), "^init.*")
						.invoke(QQSBrightnessSliderController);

//        callMethod(mBrightnessController, "checkRestrictionAndSetEnabled"); //apparently not needed

				onQsPanelAttached(mBrightnessMirrorHandler);

				setQQSVisibility();
			} catch (Throwable ignored) {
			}
		});
	}

	private boolean makeBrightnessController(Object mBrightnessSliderController) {
		mBrightnessController = null;

		try { //14 QPR1
			mBrightnessController = callMethod(brightnessControllerFactory, "create", mBrightnessSliderController);
		} catch (Throwable ignored) {
		}

		//noinspection ConstantValue
		if (mBrightnessController == null) {
			try { //13 QPR3
				mBrightnessController = BrightnessControllerClass.getClazz().getConstructors()[0].newInstance(getObjectField(brightnessControllerFactory, "mContext"), mBrightnessSliderController, getObjectField(brightnessControllerFactory, "mUserTracker"), getObjectField(brightnessControllerFactory, "mDisplayTracker"), getObjectField(brightnessControllerFactory, "mMainExecutor"), getObjectField(brightnessControllerFactory, "mBackgroundHandler"));
			} catch (Throwable ignored) {
			}
		}
		if (mBrightnessController == null) {
			try { //13 QPR2
				mBrightnessController = BrightnessControllerClass.getClazz().getConstructors()[0].newInstance(getObjectField(brightnessControllerFactory, "mContext"), mBrightnessSliderController, getObjectField(brightnessControllerFactory, "mUserTracker"), getObjectField(brightnessControllerFactory, "mMainExecutor"), getObjectField(brightnessControllerFactory, "mBackgroundHandler"));
			} catch (Throwable ignored) {
			}
		}
		if (mBrightnessController == null) {
			try { //13 QPR1
				mBrightnessController = BrightnessControllerClass.getClazz().getConstructors()[0].newInstance(getObjectField(brightnessControllerFactory, "mContext"), mBrightnessSliderController, getObjectField(brightnessControllerFactory, "mBroadcastDispatcher"), getObjectField(brightnessControllerFactory, "mBackgroundHandler"));
			} catch (Throwable ignored) {
			}
		}

		if (mBrightnessController == null) {
			try { //some custom roms added icon into signature. like ArrowOS
				ImageView icon = (ImageView) callMethod(mBrightnessSliderController, "getIconView");
				mBrightnessController = callMethod(brightnessControllerFactory, "create", icon, mBrightnessSliderController);
			} catch (Throwable ignored) {
			}
		}

		if (mBrightnessController != null) {
			if (!QQSBrightnessSupported) {
				Xprefs.edit().putBoolean("QQSBrightnessSupported", true).apply();
			}
			return true;
		} else {
			if (QQSBrightnessSupported) {
				Xprefs.edit().putBoolean("QQSBrightnessSupported", false).apply();
			}
			return false;
		}
	}

	private static void onQsPanelAttached(Object mBrightnessMirrorHandler) {
		Object mirrorController = getObjectField(mBrightnessMirrorHandler, "mirrorController");
		if (mirrorController != null) {
			callMethod(mirrorController, "addCallback", getObjectField(mBrightnessMirrorHandler, "brightnessMirrorListener"));
		}
	}

	private static void registerCallbacks(Object mBrightnessController) {
		callMethod(getObjectField(mBrightnessController, "mBackgroundHandler"), "post", getObjectField(mBrightnessController, "mStartListeningRunnable"));
	}

	private static void setController(Object mirrorHandler, Object mirrorController) {
		Object currentMirrorController = getObjectField(mirrorHandler, "mirrorController");
		if (currentMirrorController != null) {
			callMethod(currentMirrorController, "removeCallback", getObjectField(mirrorHandler, "brightnessMirrorListener"));
		}
		setObjectField(mirrorHandler, "mirrorController", mirrorController);
		if (mirrorController != null) {
			Object listener = getObjectField(mirrorHandler, "brightnessMirrorListener"); //BrightnessMirrorController#Addcalback
			if (listener != null) {
				@SuppressWarnings("rawtypes") ArraySet mBrightnessMirrorListeners = (ArraySet) getObjectField(mirrorController, "mBrightnessMirrorListeners");
				//noinspection unchecked
				mBrightnessMirrorListeners.add(listener);
			}
//			callMethod(getObjectField(mirrorHandler, "brightnessController"), "setMirror", mirrorController); //R8 removed - using custom method below
			setMirror(getObjectField(mirrorHandler, "brightnessController"), mirrorController);
		}
	}

	private static void setMirror(Object brightnessController, Object mirrorController) //Brightness controller#setMirror
	{
		Object brightnessSliderController = getObjectField(brightnessController, "mControl");
		setObjectField(brightnessSliderController, "mMirrorController", mirrorController);
		Object toggleSlider = getObjectField(mirrorController, "mToggleSliderController");

		setObjectField(brightnessSliderController, "mMirror", toggleSlider);

		if (toggleSlider != null) {
			Object mView = getObjectField(toggleSlider, "mView");
			Object slider = getObjectField(mView, "mSlider");
			callMethod(toggleSlider, "setMax", callMethod(slider, "getMax"));
			callMethod(toggleSlider, "setValue", callMethod(slider, "getProgress"));
		}
	}

	private void addTunable(Object service, Object tunable, @SuppressWarnings("SameParameterValue") String key) {
		ConcurrentHashMap<String, Set<Object>> mTunableLookup = (ConcurrentHashMap<String, Set<Object>>) getObjectField(service, "mTunableLookup");
		if (!mTunableLookup.containsKey(key)) {
			mTunableLookup.put(key, new ArraySet());
		}
		mTunableLookup.get(key).add(tunable);

		Uri uri = Settings.Secure.getUriFor(key);

		ArrayMap<Uri, String> mListeningUris = (ArrayMap<Uri, String>) getObjectField(service, "mListeningUris");
		if (!mListeningUris.containsKey(uri)) {
			mListeningUris.put(uri, key);
			callMethod(getObjectField(service, "mContentResolver"), "registerContentObserver", uri, false, getObjectField(service, "mObserver"), getObjectField(service, "mCurrentUser"));
		}
		// Send the first state.
		Runnable runnable = () -> callStaticMethod(Settings.Secure.class,
				"getStringForUser", getObjectField(service, "mContentResolver"), key, getObjectField(service, "mCurrentUser"));
		String value = (String) DejankUtilsClass.callStaticMethod("whitelistIpcs", runnable);
		callMethod(tunable, "onTuningChanged", key, value);
	}

	interface QSAutoBrightnessCallback {
		void onSettingsChanged();
	}
}