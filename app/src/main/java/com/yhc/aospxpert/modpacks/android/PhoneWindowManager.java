package com.yhc.aospxpert.modpacks.android;

import static android.content.Context.RECEIVER_EXPORTED;
import static de.robv.android.xposed.XposedBridge.log;
import static de.robv.android.xposed.XposedHelpers.callMethod;
import static de.robv.android.xposed.XposedHelpers.findClass;
import static de.robv.android.xposed.XposedHelpers.getIntField;
import static de.robv.android.xposed.XposedHelpers.getObjectField;
import static de.robv.android.xposed.XposedHelpers.newInstance;
import static com.yhc.aospxpert.modpacks.utils.SystemUtils.PackageManager;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Insets;
import android.graphics.ParcelableColorSpace;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Bundle;
import android.os.UserHandle;
import android.view.Display;
import android.view.WindowManager;

import java.lang.reflect.Constructor;
import java.util.List;

import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.yhc.aospxpert.modpacks.Constants;
import com.yhc.aospxpert.modpacks.XposedModPack;
import com.yhc.aospxpert.modpacks.utils.SystemUtils;
import com.yhc.aospxpert.modpacks.utils.toolkit.ReflectedClass;

@SuppressWarnings("RedundantThrows")
public class PhoneWindowManager extends XposedModPack {
	public static final String listenPackage = Constants.SYSTEM_FRAMEWORK_PACKAGE;

	private static final int TAKE_SCREENSHOT_PROVIDED_IMAGE = 3;

	private static final String KEY_BUFFER = "bitmap_util_buffer";
	private static final String KEY_COLOR_SPACE = "bitmap_util_color_space";

	private Object windowMan = null;
	private static boolean broadcastRegistered = false;
	private Object mDisplayManagerInternal;
	private Display mDefaultDisplay;
	private Object mDefaultDisplayPolicy;
	private Object mHandler;
	//	private boolean ScreenshotChordInsecure;
//	private final ArrayList<Object> screenshotChords = new ArrayList<>();
	private ReflectedClass ScreenshotRequestClass;
	private List<UserHandle> userHandleList;
	private String currentPackage = "";
	private int currentUser = -1;

	public PhoneWindowManager(Context context) {
		super(context);
	}

	@Override
	public void updatePrefs(String... Key) {
//		ScreenshotChordInsecure = Xprefs.getBoolean("ScreenshotChordInsecure", false);
	}

	final BroadcastReceiver broadcastReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			try {
				String action = intent.getAction();
				switch (action) {
					case Constants.ACTION_SCREENSHOT:
						takeScreenshot();
						break;
					case Constants.ACTION_HOME:
						callMethod(windowMan, "launchHomeFromHotKey", Display.DEFAULT_DISPLAY);
						break;
					case Constants.ACTION_BACK:
						try {
							callMethod(windowMan, "backKeyPress"); //pre 17
						} catch (Throwable ignored) {
							callMethod(windowMan, "backKeyPress", Display.DEFAULT_DISPLAY); //17: backKeyPress(I)Z
						}
						break;
					case Constants.ACTION_SLEEP:
						SystemUtils.sleep();
						break;
					case Constants.ACTION_SWITCH_APP_PROFILE:
						switchAppProfile();
						break;
				}
			} catch (Throwable ignored) {
			}
		}
	};

	private void takeScreenshot() {
		try {
			callMethod(windowMan, "handleScreenShot", 1); //13 QPR3 - 16
			return;
		} catch (Throwable ignored) {
		}
		try {
			callMethod(windowMan, "handleScreenShot", 1, 1); //pre 13 QPR3
			return;
		} catch (Throwable ignored) {
		}
		try { //17: PhoneWindowManager.handleScreenShot is gone; KeyGestureController uses ScreenshotHelper directly
			Object builder = newInstance(findClass("com.android.internal.util.ScreenshotRequest$Builder", null),
					1 /* TAKE_SCREENSHOT_FULLSCREEN */,
					1 /* SCREENSHOT_KEY_CHORD */);
			callMethod(builder, "setDisplayId", Display.DEFAULT_DISPLAY);
			Object screenshotRequest = callMethod(builder, "build");
			Object screenshotHelper = newInstance(findClass("com.android.internal.util.ScreenshotHelper", null), mContext);
			callMethod(screenshotHelper, "takeScreenshot", screenshotRequest, getObjectField(windowMan, "mHandler"), null);
		} catch (Throwable t) {
			log(t);
		}
	}

	private void switchAppProfile() {
		if (currentUser < 0 || currentPackage.isEmpty()) return;

		int startIndex = 0;
		for (int i = 0; i < userHandleList.size(); i++) {
			int userID = getIntField(userHandleList.get(i), "mHandle");
			if (userID == currentUser) {
				startIndex = i;
				break;
			}
		}

		boolean looped = false;
		for (int i = startIndex; i < userHandleList.size(); ) {
			i++;
			if (i > userHandleList.size() - 1 && !looped) {
				i = 0;
				looped = true;
			}

			if (isPackageAvailableForUser(currentPackage, userHandleList.get(i))) {
				switchAppToProfile(currentPackage, userHandleList.get(i));
				break;
			}
		}
	}

	private void switchAppToProfile(String packageName, UserHandle userHandle) {
		try {
			callMethod(getObjectField(windowMan, "mActivityTaskManagerInternal"),
					"startActivityAsUser",
					callMethod(mContext, "getIApplicationThread"),
					packageName,
					null,
					PackageManager().getLaunchIntentForPackage(packageName),
					null,
					0,
					null,
					getObjectField(userHandle, "mHandle"));
		} catch (Throwable ignored) {
		}
	}

	private boolean isPackageAvailableForUser(String packageName, UserHandle userHandle) {
		//noinspection unchecked
		return ((List<PackageInfo>) callMethod(mContext.getPackageManager(), "getInstalledPackagesAsUser", PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA), getObjectField(userHandle, "mHandle"))).stream().anyMatch(packageInfo -> packageInfo.packageName.equals(packageName) && packageInfo.applicationInfo.enabled);
	}

	@SuppressLint("WrongConstant")
	@Override
	public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpParam) throws Throwable {
		//noinspection unchecked
		userHandleList = (List<UserHandle>) callMethod(SystemUtils.UserManager(), "getProfiles", true);

//		Collections.addAll(screenshotChords, KEYCODE_POWER, KEYCODE_VOLUME_DOWN);

		if (!broadcastRegistered) {
			broadcastRegistered = true;

			IntentFilter intentFilter = new IntentFilter();
			intentFilter.addAction(Constants.ACTION_SCREENSHOT);
			intentFilter.addAction(Constants.ACTION_HOME);
			intentFilter.addAction(Constants.ACTION_BACK);
			intentFilter.addAction(Constants.ACTION_SLEEP);
			intentFilter.addAction(Constants.ACTION_SWITCH_APP_PROFILE);
			mContext.registerReceiver(broadcastReceiver, intentFilter, RECEIVER_EXPORTED); //for Android 14, receiver flag is mandatory
		}

		try {
			ReflectedClass PhoneWindowManagerClass = ReflectedClass.of("com.android.server.policy.PhoneWindowManager");


			PhoneWindowManagerClass
					.before("onDefaultDisplayFocusChangedLw")
					.run(param -> {
						if (param.args[0] == null) return;

						new Thread(() -> { try {
							if (callMethod(param.args[0], "getBaseType").equals(WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW)) {
								String newPackageName = (String) callMethod(param.args[0], "getOwningPackage");
								int newUserID = (int) getObjectField(callMethod(param.args[0], "getTask"), "mUserId");
								if (!newPackageName.equals(currentPackage) || newUserID != currentUser) {
									currentPackage = newPackageName;
									currentUser = newUserID;

									boolean availableOnOtherUsers = false;
									for (UserHandle userHandle : userHandleList) {
										int thisUserID = (int) getObjectField(userHandle, "mHandle");
										if (thisUserID != currentUser) {
											if (isPackageAvailableForUser(currentPackage, userHandle)) {
												availableOnOtherUsers = true;
												break;
											}
										}
									}
									sendAppProfileSwitchAvailable(availableOnOtherUsers);
								}
							}
						} catch (Throwable ignored) { //an uncaught throwable here would kill system_server
						}
						}).start();
					});

			ScreenshotRequestClass = ReflectedClass.ofIfPossible("com.android.internal.util.ScreenshotRequest"); //13 QPR3

			PhoneWindowManagerClass
					.after("enableScreen")
					.run(param -> windowMan = param.thisObject);
		} catch (Throwable ignored) {
		}
	}

	@SuppressLint("MissingPermission")
	private void sendAppProfileSwitchAvailable(boolean isAvailable) {
		new Thread(() -> {
			try {
			Intent broadcast = new Intent();
			broadcast.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
			broadcast.setAction(Constants.ACTION_PROFILE_SWITCH_AVAILABLE);
			broadcast.putExtra("available", isAvailable);
			mContext.sendBroadcast(broadcast);
			} catch (Throwable t) {
				log(t);
			}
		}).start();
	}

	/**
	 * @noinspection unused
	 */
	@Deprecated
	private void takeInsecureScreenshot() {
		if (mDisplayManagerInternal == null) {
			initVars();
		}

		Object SCBuffer = callMethod(mDisplayManagerInternal, "systemScreenshot", mDefaultDisplay.getDisplayId());

		if (ScreenshotRequestClass != null) {
			Bitmap screenshotBitmap = (Bitmap) callMethod(SCBuffer, "asBitmap");

			Object screenshotRequest = null;
			try {
				for (Constructor<?> constructor : ScreenshotRequestClass.getClazz().getDeclaredConstructors()) {
					if (constructor.getParameterCount() == 8) {
						screenshotRequest = constructor.newInstance(
								TAKE_SCREENSHOT_PROVIDED_IMAGE /* type */,
								0 /* source. 0 is global actions */,
								new ComponentName("", ""), 1 /* task id*/,
								0 /* user id */,
								screenshotBitmap,
								new Rect(0, 0, screenshotBitmap.getWidth(), screenshotBitmap.getHeight()),
								Insets.of(0, 0, 0, 0));
					}
				}
			} catch (Throwable ignored) {
			}

			if (screenshotRequest != null) {
				callMethod(getObjectField(mDefaultDisplayPolicy, "mScreenshotHelper"),
						"takeScreenshot",
						screenshotRequest,
						mHandler,
						null);
			}
		} else {
			HardwareBuffer mHardwareBuffer = (HardwareBuffer) getObjectField(SCBuffer, "mHardwareBuffer");

			ParcelableColorSpace colorSpace = new ParcelableColorSpace((ColorSpace) getObjectField(SCBuffer, "mColorSpace"));

			Bundle bundle = new Bundle();
			bundle.putParcelable(KEY_BUFFER, mHardwareBuffer);
			bundle.putParcelable(KEY_COLOR_SPACE, colorSpace);

			callMethod(getObjectField(mDefaultDisplayPolicy, "mScreenshotHelper"),
					"provideScreenshot",
					bundle,
					new Rect(0, 0, mHardwareBuffer.getWidth(), mHardwareBuffer.getHeight()),
					Insets.of(0, 0, 0, 0),
					1,
					1,
					new ComponentName("", ""),
					0,
					mHandler,
					null);
		}
	}

	private void initVars() {
		mDisplayManagerInternal = getObjectField(windowMan, "mDisplayManagerInternal");
		mDefaultDisplay = (Display) getObjectField(windowMan, "mDefaultDisplay");
		mDefaultDisplayPolicy = getObjectField(windowMan, "mDefaultDisplayPolicy");
		mHandler = getObjectField(windowMan, "mHandler");
	}

	@Override
	public boolean listensTo(String packageName) {
		return listenPackage.equals(packageName);
	}
}