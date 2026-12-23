export type SearchRouteParams = {
	account?: string | null;
	q?: string | null;
	tab?: string | null;
	filter?: string | null;
};

export function parseSearchRoute(searchParams: Pick<URLSearchParams, 'get'>): SearchRouteParams {
	return {
		account: normalizeParam(searchParams.get('account')),
		q: normalizeParam(searchParams.get('q')),
		tab: normalizeParam(searchParams.get('tab')),
		filter: normalizeParam(searchParams.get('filter')),
	};
}

export function buildSearchUrl(params: SearchRouteParams): string {
	const searchParams = new URLSearchParams();
	const account = normalizeParam(params.account);
	const q = normalizeParam(params.q);
	const tab = normalizeParam(params.tab);
	const filter = normalizeParam(params.filter);

	if (account) searchParams.set('account', account);
	if (q) searchParams.set('q', q);
	if (tab) searchParams.set('tab', tab);
	if (filter) searchParams.set('filter', filter);

	const queryString = searchParams.toString();
	return queryString ? `/search?${queryString}` : '/search';
}

export function withSearchTab(current: SearchRouteParams, nextTab: string): SearchRouteParams {
	const tab = normalizeParam(nextTab);
	return {
		...current,
		tab,
		filter: current.tab === tab ? normalizeParam(current.filter) : null,
	};
}

function normalizeParam(value: string | null | undefined): string | null {
	if (value === null || value === undefined) return null;
	const trimmed = value.trim();
	return trimmed.length > 0 ? trimmed : null;
}
