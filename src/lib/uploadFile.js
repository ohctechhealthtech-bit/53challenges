// Every file upload goes through here so photos lose their hidden metadata
// first. Phone photos carry EXIF: GPS coordinates of where they were taken
// (often a child's home or school), the device, and the time. Uploads land
// at public URLs, so that metadata must never leave the browser.
import { base44 } from '@/api/base44Client';
import { appParams } from '@/lib/app-params';

const REENCODE = new Set(['image/jpeg', 'image/jpg', 'image/png', 'image/webp', 'image/heic', 'image/heif']);

/**
 * Uploads a file (photos are cleaned first). Same reply as Core.UploadFile.
 * purpose 'entry': the server keeps the file private until the entry is
 * saved, and deletes it after a day if it never is.
 */
export async function uploadFile(file, { purpose } = {}) {
  const clean = await stripImageMetadata(file);
  return base44.integrations.Core.UploadFile(purpose ? { file: clean, purpose } : { file: clean });
}

/**
 * Same as uploadFile, but reports progress (0-100) while the bytes go up, so
 * a large video shows "Uploading 42%" rather than a spinner with no end in
 * sight. Same endpoint as the API client.
 * Falls back to the SDK if the browser has no XMLHttpRequest.
 */
export async function uploadFileWithProgress(file, onProgress, { purpose } = {}) {
  const clean = await stripImageMetadata(file);
  const viaClient = () => base44.integrations.Core.UploadFile(purpose ? { file: clean, purpose } : { file: clean });
  if (typeof XMLHttpRequest === 'undefined') return viaClient();
  try {
    return await xhrUpload(clean, onProgress, purpose);
  } catch (e) {
    // Signed-in state the SDK knows about but this request didn't carry:
    // send it the SDK's way rather than fail the entrant's upload.
    if (e.status === 401 || e.status === 403) return viaClient();
    throw e;
  }
}

function xhrUpload(clean, onProgress, purpose) {
  const body = new FormData();
  body.append('file', clean, clean.name);
  if (purpose) body.append('purpose', purpose);
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', `/api/apps/${appParams.appId}/functions/integration/UploadFile`);
    xhr.setRequestHeader('X-App-Id', String(appParams.appId));
    // Stored on this server; the session cookie goes with it (same origin).
    xhr.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable && onProgress) onProgress(Math.min(99, Math.round((e.loaded / e.total) * 100)));
    };
    xhr.onload = () => {
      let data = null;
      try { data = JSON.parse(xhr.responseText); } catch { /* not JSON */ }
      if (xhr.status >= 200 && xhr.status < 300 && data?.file_url) {
        onProgress?.(100);
        resolve(data);
      } else {
        reject(Object.assign(new Error(data?.message || data?.error || `Upload failed (${xhr.status}).`), { status: xhr.status }));
      }
    };
    xhr.onerror = () => reject(new Error('Upload failed. Please check your connection.'));
    xhr.ontimeout = xhr.onerror;
    xhr.send(body);
  });
}

/**
 * A copy of an image with no metadata: redrawn onto a canvas (which keeps
 * only pixels), with the photo's rotation applied so it still displays the
 * right way up. Non-images are returned unchanged. If redrawing fails, a JPEG
 * has its metadata segments cut out directly instead.
 */
export async function stripImageMetadata(file) {
  if (!file || !file.type || !REENCODE.has(file.type.toLowerCase())) return file;
  try {
    return await redraw(file);
  } catch {
    if (/jpe?g/i.test(file.type)) {
      try { return await cutJpegMetadata(file); } catch { /* fall through */ }
    }
    return file;
  }
}

async function redraw(file) {
  const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
  const canvas = document.createElement('canvas');
  canvas.width = bitmap.width;
  canvas.height = bitmap.height;
  canvas.getContext('2d').drawImage(bitmap, 0, 0);
  bitmap.close?.();
  const png = file.type === 'image/png';
  const type = png ? 'image/png' : 'image/jpeg';
  const blob = await new Promise((resolve, reject) =>
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('encode failed'))), type, 0.92));
  const name = png ? file.name : file.name.replace(/\.(heic|heif|webp|jpe?g)$/i, '') + '.jpg';
  return new File([blob], name, { type, lastModified: Date.now() });
}

/** Removes APP1 (EXIF / XMP) and APP13 (IPTC) segments from a JPEG. */
async function cutJpegMetadata(file) {
  const bytes = new Uint8Array(await file.arrayBuffer());
  if (bytes[0] !== 0xff || bytes[1] !== 0xd8) throw new Error('not a jpeg');
  const parts = [bytes.subarray(0, 2)];
  let i = 2;
  while (i + 4 <= bytes.length && bytes[i] === 0xff) {
    const marker = bytes[i + 1];
    if (marker === 0xda) break; // start of scan: image data follows
    const len = (bytes[i + 2] << 8) | bytes[i + 3];
    if (marker !== 0xe1 && marker !== 0xed) parts.push(bytes.subarray(i, i + 2 + len));
    i += 2 + len;
  }
  parts.push(bytes.subarray(i));
  return new File(parts, file.name, { type: file.type, lastModified: Date.now() });
}
