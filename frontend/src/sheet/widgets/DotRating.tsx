interface DotRatingProps {
  value: number;
  min?: number;
  max?: number;
  label: string;
  onChange: (nextValue: number) => void;
}

export function DotRating({ value, min = 0, max = 5, label, onChange }: DotRatingProps) {
  const dots = Array.from({ length: max }, (_, idx) => idx + 1);

  return (
      <div className="dot-track" role="group" aria-label={label}>
        {dots.map((dot) => {
          const filled = dot <= value;
          return (
              <button
                  key={dot}
                  type="button"
                  className={`dot-btn${filled ? " is-filled" : ""}`}
                  aria-label={`${label}: ${dot}`}
                  aria-pressed={filled}
                  onClick={() => {
                    const next = dot === value ? Math.max(min, dot - 1) : Math.max(min, dot);
                    onChange(next);
                  }}
              />
          );
        })}
        {value < min && <span className="small text-danger">{value}/{min}</span>}
        {value > max && <span className="small text-danger">{value}/{max}</span>}
      </div>
  );
}
