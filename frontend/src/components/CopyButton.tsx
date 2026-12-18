import { useEffect, useRef, useState } from 'react';
import { Check, Copy } from 'lucide-react';
import { copyToClipboard } from '../lib/clipboard';

interface CopyButtonProps {
  text: string;
  label?: string;
  compact?: boolean;
  onCopied?: () => void;
  onFailed?: () => void;
}

export function CopyButton({ text, label = 'Copy', compact = false, onCopied, onFailed }: CopyButtonProps) {
  const [copied, setCopied] = useState(false);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(
    () => () => {
      if (timer.current) clearTimeout(timer.current);
    },
    [],
  );

  const handleCopy = async () => {
    const ok = await copyToClipboard(text);
    if (!ok) {
      onFailed?.();
      return;
    }
    setCopied(true);
    onCopied?.();
    if (timer.current) clearTimeout(timer.current);
    timer.current = setTimeout(() => setCopied(false), 1800);
  };

  return (
    <button
      type="button"
      className={compact ? 'icon-btn' : 'btn btn-ghost btn-sm'}
      onClick={handleCopy}
      aria-label={copied ? 'Copied' : label}
      title={copied ? 'Copied!' : label}
    >
      {copied ? <Check size={15} aria-hidden="true" /> : <Copy size={15} aria-hidden="true" />}
      {!compact && <span>{copied ? 'Copied' : label}</span>}
    </button>
  );
}
