import { base44 } from '@/api/base44Client';
import { uploadFile } from '@/lib/uploadFile';

/**
 * Crops one source image to an exact size ("cover": fills the frame, trims
 * the overflow around a focal point) and returns a JPEG blob. Runs in the
 * browser, so the uploaded files are already the right size for the page
 * (no 6000px photo behind a 400px card) and carry no camera metadata
 * (location, device): a canvas re-encode drops EXIF.
 */
export async function loadImage(src) {
  const url = src instanceof Blob ? URL.createObjectURL(src) : src;
  try {
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.decoding = 'async';
    img.src = url;
    await img.decode();
    return img;
  } finally {
    if (src instanceof Blob) setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
}

export async function cropTo(img, w, h, focus = { x: 0.5, y: 0.5 }, quality = 0.84) {
  const scale = Math.max(w / img.naturalWidth, h / img.naturalHeight);
  const sw = w / scale;
  const sh = h / scale;
  const sx = Math.min(Math.max(0, img.naturalWidth * focus.x - sw / 2), img.naturalWidth - sw);
  const sy = Math.min(Math.max(0, img.naturalHeight * focus.y - sh / 2), img.naturalHeight - sh);
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  ctx.imageSmoothingQuality = 'high';
  ctx.drawImage(img, sx, sy, sw, sh, 0, 0, w, h);
  return new Promise((resolve, reject) => {
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('Could not create the image.'))), 'image/jpeg', quality);
  });
}

/** Uploads a blob to the site's media storage and returns its https URL. */
export async function uploadBlob(blob, name = 'image.jpg') {
  const file = new File([blob], name, { type: blob.type || 'image/jpeg' });
  const res = await uploadFile(file);
  const url = res?.file_url || res?.data?.file_url;
  if (!url) throw new Error('Upload failed.');
  return url;
}
