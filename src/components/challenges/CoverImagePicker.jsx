import { useRef, useState } from 'react';
import { Upload, Loader2, ImageIcon, X, Film } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { toast } from 'sonner';
import { uploadFile, uploadFileWithProgress } from '@/lib/uploadFile';
import { compressVideo } from '@/lib/compressVideo';

const fmtMB = (bytes) => `${(bytes / (1024 * 1024)).toFixed(1)} MB`;

// A preview, upload buttons, and the image URL itself — editable, so an image
// hosted elsewhere can still be pasted in. Uploads go through the same
// UploadFile integration entries use.
//
// A video cover is optional: it is compressed in the browser first, and a
// frame from it becomes the cover image (the poster), so every place that
// only shows an image still has one. Uploading a new image afterwards
// replaces just the poster.
export default function CoverImagePicker({ value, onChange, video, onVideoChange, disabled }) {
  const inputRef = useRef(null);
  const videoInputRef = useRef(null);
  const [uploading, setUploading] = useState(false);
  const [videoStatus, setVideoStatus] = useState('');
  const busy = uploading || !!videoStatus;

  const handleFile = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setUploading(true);
    try {
      const { file_url } = await uploadFile(file);
      onChange(file_url);
      toast.success('Image uploaded');
    } catch (err) {
      toast.error(err?.message || 'Upload failed');
    } finally {
      setUploading(false);
      e.target.value = '';
    }
  };

  const handleVideo = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    if (!file.type.startsWith('video/')) { toast.error('Please choose a video file.'); return; }
    try {
      setVideoStatus('Compressing 0%');
      const { file: out, poster, compressed } = await compressVideo(file, {
        onProgress: (p) => setVideoStatus(`Compressing ${p}%`),
      });
      setVideoStatus('Uploading 0%');
      const { file_url } = await uploadFileWithProgress(out, (p) => setVideoStatus(`Uploading ${p}%`));
      let posterUrl = '';
      if (poster) {
        try { posterUrl = (await uploadFile(poster)).file_url; } catch { /* keep the existing image */ }
      }
      onVideoChange?.(file_url);
      if (posterUrl) onChange(posterUrl);
      toast.success(compressed
        ? `Video uploaded (compressed ${fmtMB(file.size)} → ${fmtMB(out.size)})`
        : 'Video uploaded');
    } catch (err) {
      toast.error(err?.message || 'Video upload failed');
    } finally {
      setVideoStatus('');
    }
  };

  const clearAll = () => { onChange(''); onVideoChange?.(''); };

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-center gap-3">
        <div className="flex h-16 w-24 shrink-0 items-center justify-center overflow-hidden rounded-md bg-muted">
          {video
            ? <video src={video} poster={value || undefined} muted loop autoPlay playsInline className="h-full w-full object-cover" />
            : value
              ? <img src={value} alt="Cover preview" className="h-full w-full object-cover" />
              : <ImageIcon className="h-5 w-5 text-muted-foreground" />}
        </div>
        <Button type="button" variant="outline" size="sm" className="gap-2" disabled={disabled || busy} onClick={() => inputRef.current?.click()}>
          {uploading ? <Loader2 className="h-4 w-4 animate-spin" /> : <Upload className="h-4 w-4" />}
          {uploading ? 'Uploading…' : video ? 'Change poster image' : value ? 'Change image' : 'Upload image'}
        </Button>
        {onVideoChange && (
          <Button type="button" variant="outline" size="sm" className="gap-2" disabled={disabled || busy} onClick={() => videoInputRef.current?.click()}>
            {videoStatus ? <Loader2 className="h-4 w-4 animate-spin" /> : <Film className="h-4 w-4" />}
            {videoStatus || (video ? 'Change video' : 'Upload video')}
          </Button>
        )}
        {video && !disabled && !busy && (
          <Button type="button" variant="ghost" size="sm" className="gap-1 text-muted-foreground" onClick={() => onVideoChange('')}>
            <X className="h-4 w-4" /> Remove video
          </Button>
        )}
        {(value || video) && !disabled && !busy && (
          <Button type="button" variant="ghost" size="sm" className="gap-1 text-muted-foreground" onClick={clearAll}>
            <X className="h-4 w-4" /> Remove
          </Button>
        )}
        <input ref={inputRef} type="file" accept="image/*" className="hidden" onChange={handleFile} />
        <input ref={videoInputRef} type="file" accept="video/mp4,video/webm,video/quicktime,video/*" className="hidden" onChange={handleVideo} />
      </div>
      <input
        className="c53-input"
        placeholder="…or paste an image URL"
        disabled={disabled}
        value={value || ''}
        onChange={(e) => onChange(e.target.value)}
      />
      {onVideoChange && (
        <p className="text-xs text-muted-foreground">
          {videoStatus
            ? 'Keep this tab open while the video is compressed — it plays through once at normal speed.'
            : 'Optional video cover: compressed in your browser (max 1280px wide, first 30 seconds, no sound) and shown on banners, with a frame from it as the cover image.'}
        </p>
      )}
    </div>
  );
}
