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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.flutter.plugin.common.BinaryMessenger;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;

/**
 * A modal dialog that Java decides and Flutter draws (flutter_ui/lib/installer/hosted_dialog.dart).
 * Java holds the current {@link Spec}; every change is pushed to Dart as "state", and Dart can ask
 * for it with "getState" (a push sent before Dart's handler exists is dropped). Dart answers with
 * "choose" {seq, id}; a choice made on an older state is ignored, so a double press or a state
 * change racing the press cannot run an action twice. Not cancelable: Dart blocks Back.
 * All calls on the main thread.
 */
public final class HostedDialog implements MethodChannel.MethodCallHandler {
	public static final String PRIMARY = "primary";
	public static final String TEXT = "text";
	public static final String DESTRUCTIVE = "destructive";

	/** Shared by all dialogs so Dart can drop a "getState" reply older than a push. */
	private static int lastSeq;
	/** The instance whose handler is on each channel; an old activity's late detach must not remove it. */
	private static final Map<String, HostedDialog> owners = new HashMap<>();

	private final String name;
	private MethodChannel channel;
	@Nullable
	private Spec spec;
	private int seq = ++lastSeq;

	public HostedDialog(String name) {
		this.name = name;
	}

	public void attach(BinaryMessenger messenger) {
		channel = new MethodChannel(messenger, name);
		channel.setMethodCallHandler(this);
		owners.put(name, this);
		push();
	}

	public void detach() {
		if (channel != null && owners.get(name) == this) {
			channel.setMethodCallHandler(null);
			owners.remove(name);
		}
		channel = null;
	}

	public void show(@Nullable Spec spec) {
		this.spec = spec;
		seq = ++lastSeq;
		push();
	}

	public void hide() {
		if (spec != null) show(null);
	}

	public boolean isShowing() {
		return spec != null;
	}

	private void push() {
		if (channel != null) channel.invokeMethod("state", state());
	}

	private Map<String, Object> state() {
		Map<String, Object> m = new HashMap<>();
		m.put("seq", seq);
		m.put("visible", spec != null);
		if (spec != null) {
			m.put("title", spec.title);
			m.put("message", spec.message);
			m.put("status", spec.status);
			m.put("busy", spec.busy);
			m.put("icon", spec.icon);
			m.put("symbol", spec.symbol);
			List<Map<String, Object>> buttons = new ArrayList<>();
			for (Button b : spec.buttons) {
				Map<String, Object> bm = new HashMap<>();
				bm.put("id", b.id);
				bm.put("label", b.label);
				bm.put("kind", b.kind);
				buttons.add(bm);
			}
			m.put("buttons", buttons);
		}
		return m;
	}

	@Override
	public void onMethodCall(@NonNull MethodCall call, @NonNull MethodChannel.Result result) {
		switch (call.method) {
			case "getState" -> result.success(state());
			case "choose" -> {
				Integer s = call.argument("seq");
				String id = call.argument("id");
				result.success(null);
				if (spec == null || s == null || s != seq) return;
				for (Button b : spec.buttons) {
					if (b.id.equals(id)) {
						int before = seq;
						b.action.run();
						// Like an AlertDialog button: close unless the action showed something else
						if (seq == before) hide();
						return;
					}
				}
			}
			default -> result.notImplemented();
		}
	}

	/** What the dialog shows. [busy] adds a progress bar to the [status] line. */
	public static final class Spec {
		String title;
		String message;
		String status;
		boolean busy;
		String icon;
		String symbol;
		final List<Button> buttons = new ArrayList<>();

		public Spec title(CharSequence title) {
			this.title = title == null ? null : title.toString();
			return this;
		}

		public Spec message(CharSequence message) {
			this.message = message == null ? null : message.toString().trim();
			return this;
		}

		public Spec status(CharSequence status, boolean busy) {
			this.status = status == null ? null : status.toString();
			this.busy = busy;
			return this;
		}

		/** Image file shown above the title, if it exists. */
		public Spec icon(String path) {
			this.icon = path;
			return this;
		}

		/** Icon used when there is no image: "install", "error", "warning", "folder". */
		public Spec symbol(String symbol) {
			this.symbol = symbol;
			return this;
		}

		public Spec button(String id, CharSequence label, String kind, Runnable action) {
			buttons.add(new Button(id, label.toString(), kind, action));
			return this;
		}
	}

	private static final class Button {
		final String id;
		final String label;
		final String kind;
		final Runnable action;

		Button(String id, String label, String kind, Runnable action) {
			this.id = id;
			this.label = label;
			this.kind = kind;
			this.action = action;
		}
	}
}
