package com.yhc.aospxpert.modpacks.utils;

import static de.robv.android.xposed.XposedHelpers.callMethod;
import static de.robv.android.xposed.XposedHelpers.findFieldIfExists;
import static de.robv.android.xposed.XposedHelpers.getBooleanField;
import static de.robv.android.xposed.XposedHelpers.getFloatField;
import static de.robv.android.xposed.XposedHelpers.getIntField;
import static de.robv.android.xposed.XposedHelpers.getObjectField;
import static de.robv.android.xposed.XposedHelpers.setObjectField;

import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

public class NotificationIconContainerOverride {
	public static final int STATE_ICON = 0;
	public static final int STATE_DOT = 1;
	public static final int STATE_HIDDEN = 2;
	private static final int MAX_DOTS = 1;
	private static final int NO_VALUE = Integer.MIN_VALUE;
	public static final int LEGACY_MAX_ICONS = 4;
	private static Class<?> xTranslationFieldType;

	public static void calculateIconXTranslations(XC_MethodHook.MethodHookParam param) throws Throwable {//A13
		ViewGroup thisObject = (ViewGroup) param.thisObject;

		String xTranslationField = null;

		Object mIconStates = getObjectField(thisObject, "mIconStates");

		float translationX = (float) callMethod(thisObject, "getActualPaddingStart");
		int firstOverflowIndex = -1;
		int childCount = thisObject.getChildCount();

		float layoutEnd = getLayoutEnd(thisObject);
		setObjectField(thisObject, "mVisualOverflowStart", 0);
		setObjectField(thisObject, "mFirstVisibleIconState", null);
		for (int i = 0; i < childCount; i++) {
			View view = thisObject.getChildAt(i);
			Object iconState = callMethod(mIconStates, "get", view);

			if(xTranslationField == null)  //A13 QPR1 - QPR2 compatibility check
			{
				xTranslationField = (findFieldIfExists(iconState.getClass().getSuperclass(), "mXTranslation") == null)
						? "xTranslation"
						: "mXTranslation";
				//field may be non-public (getField only sees public ones)
				xTranslationFieldType = XposedHelpers.findField(iconState.getClass(), xTranslationField).getType();

			}

			if (getFloatField(iconState, "iconAppearAmount") == 1.0f) {
				// We only modify the mXTranslation if it's fully inside of the container
				// since during the transition to the shelf, the translations are controlled
				// from the outside
				setObjectField(iconState, xTranslationField, translationX);
			}
			if (getObjectField(thisObject, "mFirstVisibleIconState") == null) {
				setObjectField(thisObject, "mFirstVisibleIconState", iconState);
			}
			int mSpeedBumpIndex = getIntFieldOrDefault(thisObject, "mSpeedBumpIndex", -1); //removed in A17

			int maxIcons = LEGACY_MAX_ICONS; //legacy versions
			try { //viewmodel versions of the class
				maxIcons = getIntField(thisObject, "mMaxIcons");
			}
			catch (Throwable ignored){}

			boolean forceOverflow = shouldForceOverflow(i, mSpeedBumpIndex, getFloatField(iconState, "iconAppearAmount"), maxIcons);

			boolean isLastChild = i == childCount - 1;
			float drawingScale;

			try { //older versions
				drawingScale = getBooleanField(thisObject, "mOnLockScreen") && view.getClass().getName().endsWith("StatusBarIconView")
						? getIconScaleIncreased(view)
						: 1f;
			}
			catch (Throwable ignored) //A15 Beta 2
			{
				try {
					drawingScale = getBooleanField(thisObject, "mUseIncreasedIconScale") && view.getClass().getName().endsWith("StatusBarIconView")
							? getIconScaleIncreased(view)
							: 1f;
				} catch (Throwable ignored2) {
					drawingScale = 1f;
				}
			}

			setObjectField(iconState, "visibleState", getBooleanField(iconState, "hidden")
					? STATE_HIDDEN
					: STATE_ICON);

			final float overflowDotX = layoutEnd - getIntField(thisObject, "mIconSize");
			boolean isOverflowing = translationX > overflowDotX;

			if (firstOverflowIndex == -1 && (forceOverflow || isOverflowing)) {
				firstOverflowIndex = isLastChild && !forceOverflow
						? i - 1
						: i;
				setObjectField(thisObject, "mVisualOverflowStart", layoutEnd - getIntField(thisObject, "mIconSize"));
				if (forceOverflow || getBooleanField(thisObject, "mIsStaticLayout")) {
					setObjectField(thisObject, "mVisualOverflowStart", Math.min(translationX, getFloatField(thisObject, "mVisualOverflowStart")));
				}
			}
			translationX += getFloatField(iconState, "iconAppearAmount") * view.getWidth() * drawingScale;
		}
		int mNumDots = 0;
//		setObjectField(thisObject, "mNumDots", 0);
		if (firstOverflowIndex != -1) {
			translationX = getFloatField(thisObject, "mVisualOverflowStart");
			for (int i = firstOverflowIndex; i < childCount; i++) {
				View view = thisObject.getChildAt(i);
				Object iconState = callMethod(mIconStates, "get", view);
				int dotWidth = getIntField(thisObject, "mStaticDotDiameter") + getIntField(thisObject, "mDotPadding");
				setObjectField(iconState, xTranslationField, translationX);
				if (mNumDots < MAX_DOTS) {
					if (mNumDots == 0 && getFloatField(iconState, "iconAppearAmount") < 0.8f) {
						setObjectField(iconState, "visibleState", STATE_ICON);
					} else {
						setObjectField(iconState, "visibleState", STATE_DOT);
						mNumDots++;
						//setObjectField(thisObject, "mNumDots", getIntField(thisObject, "mNumDots") + 1);
					}
					translationX +=
							(mNumDots == MAX_DOTS
									? MAX_DOTS * dotWidth
									: dotWidth)
							* getFloatField(iconState, "iconAppearAmount");
					try {
						setObjectField(thisObject, "mLastVisibleIconState", iconState);
					} catch (Throwable ignored) {
					} //unfortunately classloader can't locate this field
				} else {
					setObjectField(iconState, "visibleState", STATE_HIDDEN);
				}
			}
		} else if (childCount > 0) {
			View lastChild = thisObject.getChildAt(childCount - 1);
			try {
				setObjectField(thisObject, "mLastVisibleIconState", callMethod(mIconStates, "get", lastChild));
			} catch (Throwable ignored) {
			} //unfortunately classloader can't locate this field

			setObjectField(thisObject, "mFirstVisibleIconState", callMethod(mIconStates, "get", thisObject.getChildAt(0)));
		}
		//A16+/A17 keep the overflow state in fields that other methods read
		setFieldIfExists(thisObject, "mFirstOverflowIndex", firstOverflowIndex);
		setFieldIfExists(thisObject, "mIsShowingOverflowDot", mNumDots > 0);

		if ((boolean) callMethod(thisObject, "isLayoutRtl")) {
			for (int i = 0; i < childCount; i++) {
				View view = thisObject.getChildAt(i);
				Object iconState = callMethod(mIconStates, "get", view);
				int xTranslation = xTranslationFieldType.equals(float.class)
						? Math.round(getFloatField(iconState, xTranslationField))
						: getIntField(iconState, xTranslationField);

				setObjectField(iconState, xTranslationField, thisObject.getWidth() - xTranslation - view.getWidth());
			}
		}
		//isolated icon fields are gone on A17
		Object mIsolatedIcon = findFieldIfExists(thisObject.getClass(), "mIsolatedIcon") != null
				? getObjectField(thisObject, "mIsolatedIcon")
				: null;
		if (mIsolatedIcon != null) {
			Object iconState = callMethod(mIconStates, "get", mIsolatedIcon);
			if (iconState != null) {
				// Most of the time the icon isn't yet added when this is called but only happening
				// later. The isolated icon position left should equal to the mIsolatedIconLocation
				// to ensure the icon be put at the center of the HUN icon placeholder,
				// {@See HeadsUpAppearanceController#updateIsolatedIconLocation}.
				setObjectField(iconState, "visibleState", STATE_ICON);
				setObjectField(iconState, xTranslationField, getIntField(getObjectField(thisObject, "mIsolatedIconLocation"), "left") - ((int[]) getObjectField(thisObject, "mAbsolutePosition"))[0]
						- (1 - getFloatField(getObjectField(thisObject, "mIsolatedIcon"), "mIconScale")) * (int) callMethod(mIsolatedIcon, "getWidth") / 2.0f);
			}
		}
	}

	private static boolean shouldForceOverflow(int i, int speedBumpIndex, float iconAppearAmount,
	                                           int maxVisibleIcons) {
		return speedBumpIndex != -1 && i >= speedBumpIndex
				&& iconAppearAmount > 0.0f || i >= maxVisibleIcons;
	}
//Since classloader can't find these methods, we implement them ourselves
	private static float getLayoutEnd(View v) {
		return getActualWidth(v) - getActualPaddingEnd(v);
	}

	private static int getActualWidth(View v) {
		int mActualLayoutWidth = getIntField(v, "mActualLayoutWidth");
		if (mActualLayoutWidth == NO_VALUE) {
			return v.getWidth();
		}
		return mActualLayoutWidth;
	}

	private static float getActualPaddingEnd(View v) {
		float mActualPaddingEnd = getFloatField(v, "mActualPaddingEnd");
		if (mActualPaddingEnd == NO_VALUE) {
			return v.getPaddingEnd();
		}
		return mActualPaddingEnd;
	}

	private static void setFieldIfExists(Object obj, String fieldName, Object value) {
		try {
			if (findFieldIfExists(obj.getClass(), fieldName) != null) {
				setObjectField(obj, fieldName, value);
			}
		} catch (Throwable ignored) {
		}
	}

	private static int getIntFieldOrDefault(Object obj, String fieldName, int defaultValue) {
		try {
			return findFieldIfExists(obj.getClass(), fieldName) != null
					? getIntField(obj, fieldName)
					: defaultValue;
		} catch (Throwable ignored) {
			return defaultValue;
		}
	}

	private static float getIconScaleIncreased(View v) {
		try { //A17 exposes it as a method
			return (float) callMethod(v, "getIconScaleIncreased");
		} catch (Throwable ignored) {
		}
		return (float) getIntField(v, "mStatusBarIconDrawingSizeIncreased") / getIntField(v, "mStatusBarIconDrawingSize");
	}
}
