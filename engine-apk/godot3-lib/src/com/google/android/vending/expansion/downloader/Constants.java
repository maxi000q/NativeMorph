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

import java.io.File;

public class Constants {

    public static final String TAG = "LVLDL";

    public static final String EXP_PATH = File.separator + "Android"
            + File.separator + "obb" + File.separator;

    public static final String ACTION_RETRY = "android.intent.action.DOWNLOAD_WAKEUP";

    public static final String ACTION_OPEN = "android.intent.action.DOWNLOAD_OPEN";

    public static final String ACTION_LIST = "android.intent.action.DOWNLOAD_LIST";

    public static final String ACTION_HIDE = "android.intent.action.DOWNLOAD_HIDE";

    public static final String FILENAME_SEQUENCE_SEPARATOR = "-";

    public static final String DEFAULT_USER_AGENT = "Android.LVLDM";

    public static final int BUFFER_SIZE = 4096;

    public static final int MIN_PROGRESS_STEP = 4096;

    public static final long MIN_PROGRESS_TIME = 1000;

    public static final int MAX_DOWNLOADS = 1000;

    public static final int MAX_RETRIES = 5;

    public static final int MIN_RETRY_AFTER = 30;

    public static final int MAX_RETRY_AFTER = 24 * 60 * 60;

    public static final int MAX_REDIRECTS = 5;

    public static final int RETRY_FIRST_DELAY = 30;

    public static final boolean LOGX = true;

    public static final boolean LOGV = false;

    private static final boolean LOCAL_LOGVV = false;
    public static final boolean LOGVV = LOCAL_LOGVV && LOGV;

    public static final int STATUS_SUCCESS = 200;

    public static final int STATUS_BAD_REQUEST = 400;

    public static final int STATUS_NOT_ACCEPTABLE = 406;

    public static final int STATUS_LENGTH_REQUIRED = 411;

    public static final int STATUS_PRECONDITION_FAILED = 412;

    public static final int MIN_ARTIFICIAL_ERROR_STATUS = 488;

    public static final int STATUS_FILE_ALREADY_EXISTS_ERROR = 488;

    public static final int STATUS_CANNOT_RESUME = 489;

    public static final int STATUS_CANCELED = 490;

    public static final int STATUS_UNKNOWN_ERROR = 491;

    public static final int STATUS_FILE_ERROR = 492;

    public static final int STATUS_UNHANDLED_REDIRECT = 493;

    public static final int STATUS_UNHANDLED_HTTP_CODE = 494;

    public static final int STATUS_HTTP_DATA_ERROR = 495;

    public static final int STATUS_HTTP_EXCEPTION = 496;

    public static final int STATUS_TOO_MANY_REDIRECTS = 497;

    public static final int STATUS_INSUFFICIENT_SPACE_ERROR = 498;

    public static final int STATUS_DEVICE_NOT_FOUND_ERROR = 499;

    public static final long WATCHDOG_WAKE_TIMER = 60*1000;

    public static final long ACTIVE_THREAD_WATCHDOG = 5*1000;

}
