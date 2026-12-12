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

import android.content.Context;

import io.flutter.FlutterInjector;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.embedding.engine.FlutterEngineCache;
import io.flutter.embedding.engine.FlutterEngineGroup;
import io.flutter.embedding.engine.dart.DartExecutor;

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

	public static void destroy(String id) {
		FlutterEngine engine = FlutterEngineCache.getInstance().get(id);
		if (engine != null) {
			FlutterEngineCache.getInstance().remove(id);
			engine.destroy();
		}
	}
}
