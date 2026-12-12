/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package ru.playsoftware.j2meloader.base;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;

import java.lang.ref.WeakReference;

import io.flutter.FlutterInjector;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.embedding.engine.FlutterEngineCache;
import io.flutter.embedding.engine.FlutterEngineGroup;
import io.flutter.embedding.engine.dart.DartExecutor;
import io.flutter.plugin.common.MethodChannel;

/**
 * Engines for the Flutter screens (flutter_ui/). They come from one {@link FlutterEngineGroup},
 * so a second screen starts fast and shares the Dart code in memory.
 */
public final class FlutterEngines {
	/** Launcher (MainActivity), entrypoint main() */
	public static final String LAUNCHER = "launcher";
	/** Per-game settings (ConfigActivity), entrypoint configMain() */
	public static final String CONFIG = "config";

	private static FlutterEngineGroup group;
	private static Integer lastColor;

	private FlutterEngines() {
	}

	/** The cached engine with this id, started on [entrypoint] if there is none yet. */
	public static FlutterEngine get(Context context, String id, String entrypoint) {
		FlutterEngine engine = FlutterEngineCache.getInstance().get(id);
		if (engine != null) {
			return engine;
		}
		Context app = context.getApplicationContext();
		if (group == null) {
			group = new FlutterEngineGroup(app);
		}
		String bundle = FlutterInjector.instance().flutterLoader().findAppBundlePath();
		engine = group.createAndRunEngine(app, new DartExecutor.DartEntrypoint(bundle, entrypoint));
		FlutterEngineCache.getInstance().put(id, engine);
		return engine;
	}

	/**
	 * System bar insets have one owner: BaseActivity pads the content view and hands Flutter only
	 * the keyboard inset, with the bars zeroed; WindowFrame in flutter_ui drops any padding left.
	 * The padded strip shows the window background, so Flutter reports its page color here
	 * ("j2me/window" setColor) to make them one.
	 */
	public static void bindWindow(Activity activity, FlutterEngine engine) {
		if (activity instanceof BaseActivity base) {
			base.forwardImeInsets();
		}
		WeakReference<Activity> ref = new WeakReference<>(activity);
		if (lastColor != null) {
			// Dart only reports a change: a new activity starts from the color it last sent
			paint(activity, lastColor);
		}
		new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), "j2me/window")
				.setMethodCallHandler((call, result) -> {
					Activity a = ref.get();
					if (a != null && "setColor".equals(call.method) && call.arguments instanceof Number n) {
						lastColor = n.intValue() | 0xFF000000;
						paint(a, lastColor);
					}
					result.success(null);
				});
	}

	/** Before Android 15 EdgeToEdge paints the status bar itself, so color that as well. */
	@SuppressWarnings("deprecation")
	private static void paint(Activity activity, int color) {
		activity.getWindow().setBackgroundDrawable(new ColorDrawable(color));
		activity.getWindow().setStatusBarColor(color);
	}

	public static void destroy(String id) {
		FlutterEngine engine = FlutterEngineCache.getInstance().get(id);
		if (engine != null) {
			FlutterEngineCache.getInstance().remove(id);
			engine.destroy();
		}
	}
}
