// Shrinks a cover video in the browser before it is uploaded, so the home
// page and banners load quickly. The video is played (muted) into a canvas
// at most 1280px wide and recorded again at a modest bitrate, without audio:
// covers autoplay muted, so a soundtrack would only cost bytes.
//
// Also returns a poster frame (JPEG), used as the challenge's cover_image so
// every place that shows a plain image keeps working, and so banners have
// something to show while the video loads.

const MIME_CANDIDATES = [
  'video/mp4;codecs=avc1.42E01F',
  'video/mp4;codecs=avc1',
  'video/mp4',
  'video/webm;codecs=vp9',
  'video/webm;codecs=vp8',
  'video/webm',
];

// Formats every current browser plays; anything else (e.g. .mov from an
// iPhone) is always re-encoded, even if that comes out bigger.
const PLAYABLE = /^video\/(mp4|webm)$/i;

function pickMime() {
  if (typeof MediaRecorder === 'undefined' || !MediaRecorder.isTypeSupported) return null;
  return MIME_CANDIDATES.find((m) => MediaRecorder.isTypeSupported(m)) || null;
}

function once(el, event, errorEvent = 'error') {
  return new Promise((resolve, reject) => {
    const ok = () => { cleanup(); resolve(); };
    const bad = () => { cleanup(); reject(new Error('This video could not be read by your browser. Try an MP4 file.')); };
    const cleanup = () => { el.removeEventListener(event, ok); el.removeEventListener(errorEvent, bad); };
    el.addEventListener(event, ok);
    el.addEventListener(errorEvent, bad);
  });
}

function even(n) {
  return Math.max(2, Math.round(n / 2) * 2);
}

async function grabPoster(video, canvas, ctx, at) {
  video.currentTime = at;
  await once(video, 'seeked');
  ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
  const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.85));
  return blob ? new File([blob], 'cover-poster.jpg', { type: 'image/jpeg', lastModified: Date.now() }) : null;
}

/**
 * @returns {Promise<{ file: File, poster: File|null, compressed: boolean }>}
 */
export async function compressVideo(file, {
  maxWidth = 1280,
  maxSeconds = 30,
  bitrate = 1_500_000,
  fps = 30,
  onProgress,
} = {}) {
  const url = URL.createObjectURL(file);
  const video = document.createElement('video');
  video.muted = true;
  video.playsInline = true;
  video.preload = 'auto';
  video.src = url;

  try {
    await once(video, 'loadeddata');
    const srcW = video.videoWidth || 1280;
    const srcH = video.videoHeight || 720;
    const scale = Math.min(1, maxWidth / srcW);
    const canvas = document.createElement('canvas');
    canvas.width = even(srcW * scale);
    canvas.height = even(srcH * scale);
    const ctx = canvas.getContext('2d');

    const duration = Number.isFinite(video.duration) ? video.duration : maxSeconds;
    const limit = Math.min(duration, maxSeconds);
    const poster = await grabPoster(video, canvas, ctx, Math.min(1, limit * 0.1)).catch(() => null);

    const mime = pickMime();
    if (!mime || !canvas.captureStream) {
      if (!PLAYABLE.test(file.type)) throw new Error('Your browser cannot convert this video. Please upload an MP4.');
      return { file, poster, compressed: false };
    }

    video.currentTime = 0;
    await once(video, 'seeked');

    const stream = canvas.captureStream(fps);
    const recorder = new MediaRecorder(stream, { mimeType: mime, videoBitsPerSecond: bitrate });
    const chunks = [];
    recorder.ondataavailable = (e) => { if (e.data?.size) chunks.push(e.data); };
    const stopped = new Promise((resolve) => { recorder.onstop = resolve; });

    let done = false;
    const finish = () => {
      if (done) return;
      done = true;
      video.pause();
      if (recorder.state !== 'inactive') recorder.stop();
      stream.getTracks().forEach((t) => t.stop());
    };

    const draw = () => {
      if (done) return;
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
      onProgress?.(Math.min(99, Math.round((video.currentTime / limit) * 100)));
      if (video.currentTime >= limit || video.ended) { finish(); return; }
      if (video.requestVideoFrameCallback) video.requestVideoFrameCallback(draw);
      else requestAnimationFrame(draw);
    };

    video.addEventListener('ended', finish);
    recorder.start(1000);
    await video.play();
    draw();
    // A hidden tab stops frame callbacks; this keeps the stop condition alive.
    const watchdog = setInterval(() => {
      if (video.currentTime >= limit || video.ended) finish();
    }, 500);
    await stopped;
    clearInterval(watchdog);
    onProgress?.(100);

    const type = mime.split(';')[0];
    const ext = type === 'video/mp4' ? 'mp4' : 'webm';
    const blob = new Blob(chunks, { type });
    const base = file.name.replace(/\.[^.]+$/, '') || 'cover';
    const out = new File([blob], `${base}-cover.${ext}`, { type, lastModified: Date.now() });

    // Keep the original when it is already small and playable everywhere.
    if (!blob.size || (PLAYABLE.test(file.type) && blob.size >= file.size && duration <= maxSeconds)) {
      return { file, poster, compressed: false };
    }
    return { file: out, poster, compressed: true };
  } finally {
    video.removeAttribute('src');
    video.load();
    URL.revokeObjectURL(url);
  }
}
