/**************************************************************************/
/*  OvrConfigChooser.java                                                 */
/**************************************************************************/
/*                         This file is part of:                          */
/*                             GODOT ENGINE                               */
/*                        https://godotengine.org                         */
/**************************************************************************/
/* Copyright (c) 2014-present Godot Engine contributors (see AUTHORS.md). */
/* Copyright (c) 2007-2014 Juan Linietsky, Ariel Manzur.                  */
/*                                                                        */
/* Permission is hereby granted, free of charge, to any person obtaining  */
/* a copy of this software and associated documentation files (the        */
/* "Software"), to deal in the Software without restriction, including    */
/* without limitation the rights to use, copy, modify, merge, publish,    */
/* distribute, sublicense, and/or sell copies of the Software, and to     */
/* permit persons to whom the Software is furnished to do so, subject to  */
/* the following conditions:                                              */
/*                                                                        */
/* The above copyright notice and this permission notice shall be         */
/* included in all copies or substantial portions of the Software.        */
/*                                                                        */
/* THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,        */
/* EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF     */
/* MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. */
/* IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY   */
/* CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT,   */
/* TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE      */
/* SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.                 */
/**************************************************************************/

package org.nativemorph.god3x.xr.ovr;

import org.nativemorph.god3x.gl.GLSurfaceView;

import android.opengl.EGLExt;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;

public class OvrConfigChooser implements GLSurfaceView.EGLConfigChooser {
	private static final int[] CONFIG_ATTRIBS = {
		EGL10.EGL_RED_SIZE, 8,
		EGL10.EGL_GREEN_SIZE, 8,
		EGL10.EGL_BLUE_SIZE, 8,
		EGL10.EGL_ALPHA_SIZE, 8,
		EGL10.EGL_DEPTH_SIZE, 0,
		EGL10.EGL_STENCIL_SIZE, 0,
		EGL10.EGL_SAMPLES, 0,
		EGL10.EGL_NONE
	};

	@Override
	public EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {

		int[] numConfig = new int[1];
		if (!egl.eglGetConfigs(display, null, 0, numConfig)) {
			throw new IllegalArgumentException("eglGetConfigs failed.");
		}

		int configsCount = numConfig[0];
		if (configsCount <= 0) {
			throw new IllegalArgumentException("No configs match configSpec");
		}

		EGLConfig[] configs = new EGLConfig[configsCount];
		if (!egl.eglGetConfigs(display, configs, configsCount, numConfig)) {
			throw new IllegalArgumentException("eglGetConfigs #2 failed.");
		}

		int[] value = new int[1];
		for (EGLConfig config : configs) {
			egl.eglGetConfigAttrib(display, config, EGL10.EGL_RENDERABLE_TYPE, value);
			if ((value[0] & EGLExt.EGL_OPENGL_ES3_BIT_KHR) != EGLExt.EGL_OPENGL_ES3_BIT_KHR) {
				continue;
			}

			egl.eglGetConfigAttrib(display, config, EGL10.EGL_SURFACE_TYPE, value);
			if ((value[0] & (EGL10.EGL_WINDOW_BIT | EGL10.EGL_PBUFFER_BIT)) != (EGL10.EGL_WINDOW_BIT | EGL10.EGL_PBUFFER_BIT)) {
				continue;
			}

			int attribIndex = 0;
			while (CONFIG_ATTRIBS[attribIndex] != EGL10.EGL_NONE) {
				egl.eglGetConfigAttrib(display, config, CONFIG_ATTRIBS[attribIndex], value);
				if (value[0] != CONFIG_ATTRIBS[attribIndex + 1]) {

					break;
				}

				attribIndex += 2;
			}

			if (CONFIG_ATTRIBS[attribIndex] == EGL10.EGL_NONE) {

				return config;
			}
		}
		return null;
	}
}
