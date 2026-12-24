import { useEffect, useState } from 'react';
import { ApiError, getSatisfaction } from '../api/client';
import type { SatisfactionSummary, TrendPoint } from '../api/types';
import PalimpsestReviews from '../components/PalimpsestReviews';

const RATING_LABELS: Record<string, string> = {
  clarity: 'Clarity after clarification',
  usefulness: 'Question usefulness',
  accuracy: 'Brief accuracy',
  overall: 'Overall satisfaction',
};

function TrendChart({ trend }: { trend: TrendPoint[] }) {
  const width = 640;
  const height = 240;
  const padLeft = 44;
  const padRight = 24;
  const padTop = 20;
  const padBottom = 44;
  const plotW = width - padLeft - padRight;
  const plotH = height - padTop - padBottom;
  const yFor = (value: number) => padTop + plotH - ((value - 1) / 4) * plotH;
  const xFor = (index: number) =>
    trend.length <= 1 ? padLeft + plotW / 2 : padLeft + (index / (trend.length - 1)) * plotW;
  const points = trend.map((point, i) => ({ ...point, x: xFor(i), y: yFor(point.averageOverall) }));
  const path = points.map((p, i) => `${i === 0 ? 'M' : 'L'} ${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(' ');
  const first = trend[0];
  const last = trend[trend.length - 1];
  const description =
    `Satisfaction trend with ${trend.length} ${trend.length === 1 ? 'day' : 'days'} of data. ` +
    trend
      .map((p) => `${p.date}: ${p.averageOverall} out of 5 from ${p.count} ${p.count === 1 ? 'submission' : 'submissions'}`)
      .join('. ') +
    '.';

  return (
    <figure className="chart-figure">
      <svg
        viewBox={`0 0 ${width} ${height}`}
        className="trend-chart"
        role="img"
        aria-label={description}
        preserveAspectRatio="xMidYMid meet"
      >
        {[1, 2, 3, 4, 5].map((tick) => (
          <g key={tick}>
            <line
              x1={padLeft}
              x2={width - padRight}
              y1={yFor(tick)}
              y2={yFor(tick)}
              className="chart-grid"
            />
            <text x={padLeft - 10} y={yFor(tick) + 4} textAnchor="end" className="chart-axis-text">
              {tick}
            </text>
          </g>
        ))}
        <text
          x={14}
          y={padTop + plotH / 2}
          transform={`rotate(-90 14 ${padTop + plotH / 2})`}
          textAnchor="middle"
          className="chart-axis-label"
        >
          Rating (1–5)
        </text>
        {trend.length > 1 && <path d={path} className="chart-line" fill="none" />}
        {points.map((p) => (
          <g key={p.date}>
            <circle cx={p.x} cy={p.y} r={5} className="chart-point">
              <title>{`${p.date}: ${p.averageOverall} / 5 (${p.count} submissions)`}</title>
            </circle>
            <text x={p.x} y={p.y - 11} textAnchor="middle" className="chart-point-label">
              {p.averageOverall}
            </text>
          </g>
        ))}
        <text x={padLeft} y={height - 16} textAnchor="start" className="chart-axis-text">
          {first.date}
        </text>
        {trend.length > 1 && (
          <text x={width - padRight} y={height - 16} textAnchor="end" className="chart-axis-text">
            {last.date}
          </text>
        )}
        <text x={padLeft + plotW / 2} y={height - 2} textAnchor="middle" className="chart-axis-label">
          Date (UTC)
        </text>
      </svg>
      <figcaption className="sr-only">{description}</figcaption>
      <details className="chart-table">
        <summary>View chart data as a table</summary>
        <table className="data-table">
          <thead>
            <tr>
              <th scope="col">Date</th>
              <th scope="col">Average overall rating</th>
              <th scope="col">Submissions</th>
            </tr>
          </thead>
          <tbody>
            {trend.map((p) => (
              <tr key={p.date}>
                <td>{p.date}</td>
                <td>{p.averageOverall} / 5</td>
                <td>{p.count}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </figure>
  );
}

export default function InsightsPage() {
  const [data, setData] = useState<SatisfactionSummary | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    getSatisfaction()
      .then((summary) => {
        if (active) setData(summary);
      })
      .catch((e) => {
        if (active) setError(e instanceof ApiError ? e.message : 'Could not load client insights.');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [reloadKey]);

  if (loading) {
    return (
      <main className="page insights-page">
        <p role="status" aria-live="polite" className="loading-note">
          Loading client reviews and insights…
        </p>
        <p className="field-help" style={{ textAlign: 'center', marginTop: '8px' }}>
          First visit can take 30–60 seconds while the free server starts. This page waits and tries
          again by itself.
        </p>
      </main>
    );
  }

  if (error || !data) {
    return (
      <main className="page insights-page">
        <p role="alert" className="alert alert-danger">
          {error ?? 'Could not load client insights.'}
        </p>
        <button type="button" className="btn btn-small" onClick={() => setReloadKey((k) => k + 1)}>
          Try again
        </button>
      </main>
    );
  }

  const maxDist = Math.max(1, ...Object.values(data.distribution));

  return (
    <main className="page insights-page">
      <header className="page-head">
        <span className="eyebrow">Anonymous client satisfaction</span>
        <h1>Client insights</h1>
        <p className="lede">
          Ratings and reviews come only from client feedback submissions. ScopeSignal does not generate
          ratings or generate testimonials. We do not verify client identity.
        </p>
      </header>

      <section className="reviews-section" aria-labelledby="reviews-heading">
        <div className="reviews-head">
          <span className="eyebrow">From real clients</span>
          <h2 id="reviews-heading">Client reviews</h2>
          <p className="panel-hint">
            Only comments that clients agreed to share are shown. Reviews are anonymous, cleaned of
            personal details and never generated or edited by ScopeSignal.
          </p>
        </div>
        <PalimpsestReviews reviews={data.reviews ?? []} />
      </section>

      {!data.sufficient ? (
        <section className="card empty-panel" aria-labelledby="collecting-heading">
          <h2 id="collecting-heading">Client insights are being collected</h2>
          <p>{data.message}</p>
          <p className="field-help">
            {data.submissionCount} of {data.threshold} feedback submissions collected so far. Detailed
            statistics appear only after the privacy threshold is reached.
          </p>
        </section>
      ) : (
        <>
          <p className="insight-label">{data.label} Anonymous and not identity-verified.</p>
          <dl className="kpi-grid insights-kpis">
            <div className="kpi-card kpi-emphasis">
              <dt>Overall satisfaction</dt>
              <dd>
                {data.overallAverage?.toFixed(1)}
                <span className="kpi-unit"> / 5</span>
              </dd>
            </div>
            <div className="kpi-card">
              <dt>Submissions</dt>
              <dd>{data.submissionCount}</dd>
            </div>
            {Object.entries(data.averages)
              .filter(([key]) => key !== 'overall')
              .map(([key, value]) => (
                <div className="kpi-card" key={key}>
                  <dt>{RATING_LABELS[key] ?? key}</dt>
                  <dd>
                    {value.toFixed(1)}
                    <span className="kpi-unit"> / 5</span>
                  </dd>
                </div>
              ))}
          </dl>

          <div className="insights-two-col">
            <section className="card" aria-labelledby="distribution-heading">
              <h2 id="distribution-heading">Rating distribution</h2>
              <ul className="bar-list" aria-label="Overall rating distribution">
                {[5, 4, 3, 2, 1].map((star) => {
                  const count = data.distribution[String(star)] ?? 0;
                  return (
                    <li key={star} className="bar-row">
                      <span className="bar-label">
                        {star} <span aria-hidden="true" className="star-gold">★</span>
                        <span className="sr-only"> stars</span>
                      </span>
                      <span className="bar-track">
                        <span
                          className="bar-fill bar-gold"
                          style={{ width: `${(count / maxDist) * 100}%` }}
                        />
                      </span>
                      <span className="bar-value">{count}</span>
                    </li>
                  );
                })}
              </ul>
            </section>

            <section className="card" aria-labelledby="trend-heading">
              <h2 id="trend-heading">Satisfaction trend</h2>
              {data.trend.length === 0 ? (
                <p className="empty-state">No trend data yet.</p>
              ) : (
                <TrendChart trend={data.trend} />
              )}
            </section>
          </div>
        </>
      )}
    </main>
  );
}
