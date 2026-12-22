"use client";

import { ImagePlus, X } from "lucide-react";
import { useEffect, useMemo } from "react";

/** Choix d'une photo (jpeg, png ou webp) avec aperçu. Le fichier est envoyé par le parent après la création. */
export function PhotoField({ file, onChange }: { file: File | null; onChange: (f: File | null) => void }) {
  const preview = useMemo(() => (file ? URL.createObjectURL(file) : null), [file]);
  useEffect(() => () => { if (preview) URL.revokeObjectURL(preview); }, [preview]);

  return (
    <div className="flex items-center gap-3">
      <label className="flex size-16 shrink-0 cursor-pointer items-center justify-center overflow-hidden rounded-lg border border-dashed border-stone-300 bg-stone-50 text-stone-400 transition-colors hover:border-brand-400 hover:text-brand-600" title="Choisir une photo">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        {preview ? <img src={preview} alt="Aperçu" className="size-full object-cover" /> : <ImagePlus className="size-6" />}
        <input type="file" accept="image/jpeg,image/png,image/webp" className="hidden" onChange={(e) => onChange(e.target.files?.[0] ?? null)} />
      </label>
      <div className="min-w-0 text-xs text-stone-500">
        {file ? (
          <>
            <div className="truncate font-medium text-stone-700">{file.name}</div>
            <button type="button" className="mt-0.5 inline-flex items-center gap-1 text-red-600 hover:underline" onClick={() => onChange(null)}>
              <X className="size-3" /> Retirer
            </button>
          </>
        ) : (
          "JPEG, PNG ou WebP, 5 Mo max"
        )}
      </div>
    </div>
  );
}
