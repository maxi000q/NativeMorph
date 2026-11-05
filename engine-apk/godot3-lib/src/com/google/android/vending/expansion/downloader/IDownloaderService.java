/*
 * Copyright (C) 2012 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.android.vending.expansion.downloader;

import com.google.android.vending.expansion.downloader.impl.DownloaderService;
import android.os.Messenger;

public interface IDownloaderService {

    public static final int FLAGS_DOWNLOAD_OVER_CELLULAR = 1;

    void requestAbortDownload();

    void requestPauseDownload();

    void requestContinueDownload();

    void setDownloadFlags(int flags);

    void requestDownloadStatus();

    void onClientUpdated(Messenger clientMessenger);
}
