import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import BriefTab from './BriefTab';
import type { ScopeBrief } from '../api/types';
import { SESSION_ID, sampleBrief } from '../test/fixtures';

const MARKDOWN = '# Scope brief\n\n- [ ] The website must contain five pages.\n';

function jsonResponse(data: unknown) {
  return { ok: true, status: 200, json: async () => data, text: async () => MARKDOWN };
}

function errorResponse(status: number, code: string, message: string) {
  return { ok: false, status, json: async () => ({ error: { code, message, fields: {} } }) };
}

beforeEach(() => {
  Object.defineProperty(navigator, 'clipboard', {
    value: { writeText: vi.fn().mockResolvedValue(undefined) },
    configurable: true,
  });
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  Reflect.deleteProperty(navigator, 'clipboard');
  Reflect.deleteProperty(URL, 'createObjectURL');
  Reflect.deleteProperty(URL, 'revokeObjectURL');
});

describe('BriefTab', () => {
  it('loads and shows the brief with checklist, history and disclaimer', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse(sampleBrief())));
    render(<BriefTab sessionId={SESSION_ID} />);

    expect(await screen.findByRole('heading', { name: 'Scope brief' })).toBeInTheDocument();
    expect(fetch).toHaveBeenCalledWith(`/api/analyses/${SESSION_ID}/brief`, undefined);
    expect(screen.getByLabelText('Project title')).toHaveValue('Scope brief: Hi, we need a modern five-page website');
    expect(screen.getByLabelText('Objective')).toHaveValue('To be confirmed');
    expect(screen.getByLabelText('Confirmed deliverables item 1')).toHaveValue('The website must contain five pages.');
    expect(screen.getByLabelText('Client responsibilities item 1')).toHaveValue('The client will provide the content.');
    expect(screen.getByLabelText('To be confirmed item 1')).toHaveValue('Deadline: To be confirmed');
    expect(screen.getByRole('checkbox', { name: 'The website must contain five pages.' })).toBeInTheDocument();
    expect(screen.getByText('What is the target delivery date?')).toBeInTheDocument();
    expect(screen.getByText('No answer yet')).toBeInTheDocument();
    expect(screen.getByText('Draft')).toBeInTheDocument();
    expect(screen.getByText('This is a project scope clarification record, not a legal contract.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Save brief' })).toBeDisabled();
  });

  it('edits sections, adds an item and saves the trimmed brief', async () => {
    const fetchMock = vi.fn().mockImplementation(async (_url: string, init?: RequestInit) => {
      if (init?.method === 'PUT') {
        const body = JSON.parse(String(init.body));
        return jsonResponse({ ...sampleBrief(), ...body });
      }
      return jsonResponse(sampleBrief());
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<BriefTab sessionId={SESSION_ID} />);

    const item = await screen.findByLabelText('Confirmed deliverables item 1');
    await user.clear(item);
    await user.type(item, 'Five-page consulting website');
    await user.click(screen.getByRole('button', { name: 'Add Confirmed deliverables item' }));
    await user.type(screen.getByLabelText('Confirmed deliverables item 2'), 'Contact page');
    expect(screen.getByText('You have unsaved changes.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Save brief' }));

    expect(await screen.findByText(/Brief saved\. Manual edits are kept/)).toBeInTheDocument();
    const putCall = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT');
    expect(putCall?.[0]).toBe(`/api/analyses/${SESSION_ID}/brief`);
    const body = JSON.parse(String(putCall?.[1]?.body));
    expect(body.projectTitle).toBe('Scope brief: Hi, we need a modern five-page website');
    expect(body.deliverables).toEqual(['Five-page consulting website', 'Contact page']);
    expect(body.features).toEqual([]);
    expect(body.clientResponsibilities).toEqual(['The client will provide the content.']);
  });

  it('rejects an empty title before calling the API', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(sampleBrief()));
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<BriefTab sessionId={SESSION_ID} />);

    const title = await screen.findByLabelText('Project title');
    await user.clear(title);
    await user.click(screen.getByRole('button', { name: 'Save brief' }));

    expect(screen.getByRole('alert')).toHaveTextContent('Add a project title');
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(false);
  });

  it('regenerates the brief from accepted data', async () => {
    const fresh: ScopeBrief = {
      ...sampleBrief(),
      objective: 'Deliver a consulting website.',
      deliverables: ['Regenerated deliverable.'],
    };
    const fetchMock = vi.fn().mockImplementation(async (url: string, init?: RequestInit) => {
      if (init?.method === 'POST' && url.endsWith('/brief/regenerate')) {
        return jsonResponse(fresh);
      }
      return jsonResponse(sampleBrief());
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<BriefTab sessionId={SESSION_ID} />);

    await screen.findByLabelText('Confirmed deliverables item 1');
    await user.click(screen.getByRole('button', { name: 'Regenerate from accepted data' }));
    // A confirmation step protects manual edits: nothing is sent yet.
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);
    await user.click(screen.getByRole('button', { name: 'Confirm regenerate' }));

    expect(await screen.findByText(/Brief regenerated from accepted data/)).toBeInTheDocument();
    expect(screen.getByLabelText('Confirmed deliverables item 1')).toHaveValue('Regenerated deliverable.');
    expect(screen.getByLabelText('Objective')).toHaveValue('Deliver a consulting website.');
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/brief/regenerate`,
      expect.objectContaining({ method: 'POST' }),
    );
  });

  it('warns about manual edits and cancels regenerate without calling the API', async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      jsonResponse({ ...sampleBrief(), manualSections: ['projectTitle', 'deliverables'] }),
    );
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<BriefTab sessionId={SESSION_ID} />);

    await screen.findByLabelText('Confirmed deliverables item 1');
    expect(screen.getByText(/Your manual edits are kept in: Project title, Confirmed deliverables/)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Regenerate from accepted data' }));
    expect(screen.getByRole('group', { name: 'Confirm regenerate' })).toHaveTextContent('Project title, Confirmed deliverables');
    await user.click(screen.getByRole('button', { name: 'Cancel' }));

    expect(screen.queryByRole('group', { name: 'Confirm regenerate' })).not.toBeInTheDocument();
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false);
  });

  it('copies the Markdown export to the clipboard', async () => {
    const fetchMock = vi.fn().mockImplementation(async (url: string) => {
      if (url.endsWith('/export?format=md')) {
        return { ok: true, status: 200, text: async () => MARKDOWN };
      }
      return jsonResponse(sampleBrief());
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<BriefTab sessionId={SESSION_ID} />);

    await screen.findByLabelText('Confirmed deliverables item 1');
    await user.click(screen.getByRole('button', { name: 'Copy as Markdown' }));

    expect(await screen.findByText('Brief copied as Markdown.')).toBeInTheDocument();
    // userEvent.setup() installs its own clipboard stub; readText returns what ScopeSignal wrote.
    expect(await navigator.clipboard.readText()).toBe(MARKDOWN);
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/analyses/${SESSION_ID}/export?format=md`,
      undefined,
    );
  });

  it('downloads the Markdown export as a file', async () => {
    Object.defineProperty(URL, 'createObjectURL', { value: vi.fn(() => 'blob:mock'), configurable: true });
    Object.defineProperty(URL, 'revokeObjectURL', { value: vi.fn(), configurable: true });
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
    const fetchMock = vi.fn().mockImplementation(async (url: string) => {
      if (url.endsWith('/export?format=md')) {
        return { ok: true, status: 200, text: async () => MARKDOWN };
      }
      return jsonResponse(sampleBrief());
    });
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<BriefTab sessionId={SESSION_ID} />);

    await screen.findByLabelText('Confirmed deliverables item 1');
    await user.click(screen.getByRole('button', { name: 'Download .md' }));

    expect(await screen.findByText('Brief downloaded as Markdown.')).toBeInTheDocument();
    expect(URL.createObjectURL).toHaveBeenCalled();
    expect(clickSpy).toHaveBeenCalled();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:mock');
  });

  it('shows a clear error when the brief cannot be loaded and allows a retry', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(errorResponse(404, 'NOT_FOUND', 'This analysis session was not found. It may have expired.'))
      .mockResolvedValueOnce(jsonResponse(sampleBrief()));
    vi.stubGlobal('fetch', fetchMock);
    const user = userEvent.setup();
    render(<BriefTab sessionId={SESSION_ID} />);

    expect(await screen.findByRole('alert')).toHaveTextContent('was not found');

    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByLabelText('Project title')).toHaveValue(
      'Scope brief: Hi, we need a modern five-page website',
    );
  });
});
