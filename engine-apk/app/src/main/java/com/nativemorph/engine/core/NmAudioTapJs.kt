package com.nativemorph.engine.core

const val NM_AUDIO_TAP_JS = """
(function(){
  if (window.__nmTap) return;
  var SR = 44100;
  var CH = 2;
  var state = { ready: false };
  window.__nmTap = state;

  function ShortArray(n){ return new Int16Array(n); }
  function ByteArray(n){ return new Uint8Array(n); }

  function NativeBridge(){
    if (window.NativeMorphAudio) return window.NativeMorphAudio;
    return null;
  }

  function ensureCtx(){
    try {
      if (state.ctx && state.ctx.state !== 'closed') return state.ctx;
      var AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return null;
      var ctx = new AC({ sampleRate: SR });
      state.ctx = ctx;
      state.probe = ctx.createOscillator();
      state.probeGain = ctx.createGain();
      state.probeGain.gain.value = 0.0001;
      state.probe.connect(state.probeGain);
      state.probe.start();
      hookDest(ctx);
      return ctx;
    } catch (e) { return null; }
  }

  function hookDest(ctx){
    var dest = ctx.destination;
    if (dest.__nmHooked) return;
    dest.__nmHooked = true;
    var orig = dest.__proto__;
    var origConnect = orig.connect ? orig.connect.bind(dest) : null;
    if (!origConnect) return;
    try {
      Object.getPrototypeOf(dest).connect = function(node, a, b){
        state.pending = node;
        try { return origConnect(node, a, b); } catch (e) { return node; }
      };
    } catch (e) {}
    try {
      state.probeGain.connect(dest);
    } catch (e) {}
  }

  function tapNode(node){
    if (!node || state.tap || !state.ctx) return;
    try {
      var tap = state.ctx.createScriptProcessor(4096, CH, CH);
      tap.onaudioprocess = function(ev){
        var ib = ev.inputBuffer;
        var n = ib.length;
        var l = ib.getChannelData(0);
        var r = ib.numberOfChannels > 1 ? ib.getChannelData(1) : l;
        var pcm = ShortArray(n * CH);
        var o = 0;
        for (var i = 0; i < n; i++){
          var lv = l[i]; var rv = r[i];
          if (lv > 1) lv = 1; else if (lv < -1) lv = -1;
          if (rv > 1) rv = 1; else if (rv < -1) rv = -1;
          pcm[o++] = (lv * 32767) | 0;
          pcm[o++] = (rv * 32767) | 0;
        }
        var bytes = ByteArray(pcm.length * 2);
        var dv = new DataView(bytes.buffer);
        for (var j = 0; j < pcm.length; j++) dv.setInt16(j*2, pcm[j], true);
        var bridge = NativeBridge();
        if (bridge && bridge.pcm) bridge.pcm(SR, bytes.buffer);
      };
      node.connect(tap);
      tap.connect(state.sink || makeSilentSink());
      state.tap = tap;
    } catch (e) {}
  }

  function makeSilentSink(){
    try {
      var g = state.ctx.createGain();
      g.gain.value = 0;
      g.connect(state.ctx.destination);
      state.sink = g;
      return g;
    } catch (e) { return state.ctx.destination; }
  }

  function periodic(){
    var ctx = ensureCtx();
    if (!ctx) return;
    if (!state.tap) {
      if (state.pending) tapNode(state.pending);
      else if (ctx.destination) tapNode(ctx.destination);
    }
    if (ctx.state === 'suspended') { try { ctx.resume(); } catch(e){} }
  }

  setInterval(periodic, 500);
  periodic();

  ['pointerdown','touchstart','keydown'].forEach(function(ev){
    document.addEventListener(ev, function(){ ensureCtx(); }, { once: false, passive: true });
  }, this);
})();
"""
