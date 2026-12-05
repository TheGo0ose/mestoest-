export function BrandLogo({ size = 40 }: { size?: number }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 40 40"
      fill="none"
      aria-hidden="true"
      className="shrink-0"
    >
      <rect width="40" height="40" rx="11" fill="#FDE7E0" />
      <path
        d="M20 13.8c.3-3.9 3.1-6.5 6.9-6.2.3 3.8-2.3 6.8-6.2 6.8-.4 0-.6-.2-.7-.6Z"
        fill="#1E7B3C"
      />
      <circle cx="20" cy="14.2" r="1.5" fill="#EA580C" />
      <path d="M10.5 24.5a9.5 9.5 0 0 1 19 0H10.5Z" fill="#F97316" />
      <path
        d="M13.8 22a6.7 6.7 0 0 1 4-3.8"
        stroke="#FFF7F4"
        strokeWidth="1.8"
        strokeLinecap="round"
      />
      <rect x="8.5" y="26.5" width="23" height="2.6" rx="1.3" fill="#EA580C" />
      <path d="M20 29.1v3.4M15.5 32.5h9" stroke="#EA580C" strokeWidth="2.2" strokeLinecap="round" />
    </svg>
  );
}
