/*
 *  Copyright 2026 Nikita Shakarun
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package ru.woesss.j2me.installer;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;

import java.util.List;

import ru.playsoftware.j2meloader.base.NativeDialogRenderer;

/**
 * The installer as a popup over the app that opened a JAR (File Manager), like Android's own
 * package installer: a transparent window with only the install / update dialog, drawn as the
 * platform's AlertDialog, closed when the install is done. Opened by explicit intent, so
 * "Open with" still lists the launcher.
 */
public class InstallActivity extends FragmentActivity {
	private NativeDialogRenderer renderer;

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		InstallerChannel installer = InstallerChannel.get(this);
		renderer = new NativeDialogRenderer(this, installer.dialog(), installer::onPopupShown);
		installer.attachPopup(this, renderer, this::finish);
		if (savedInstanceState == null) {
			Uri uri = getIntent().getData();
			if (uri == null) {
				finish();
				return;
			}
			installer.install(List.of(uri));
		}
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		Uri uri = intent.getData();
		if (uri != null) InstallerChannel.get(this).install(List.of(uri));
	}

	@Override
	protected void onDestroy() {
		InstallerChannel.get(this).detach(this);
		renderer.release();
		super.onDestroy();
	}
}
