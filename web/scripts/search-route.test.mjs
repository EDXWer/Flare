import assert from 'node:assert/strict';
import test from 'node:test';
import {
	buildSearchUrl,
	parseSearchRoute,
	withSearchTab,
} from '../src/lib/deeplink/searchRoute.ts';

test('buildSearchUrl omits empty params and returns /search when all are blank', () => {
	assert.equal(buildSearchUrl({}), '/search');
	assert.equal(
		buildSearchUrl({ account: '', q: '   ', tab: '', filter: null }),
		'/search',
	);
	assert.equal(
		buildSearchUrl({ account: 'guest', q: 'cats', tab: '', filter: undefined }),
		'/search?account=guest&q=cats',
	);
});

test('buildSearchUrl and parseSearchRoute round-trip account, q, tab, and filter', () => {
	const input = {
		account: 'guest-plugin@Pixiv@pixiv.net',
		q: '初音ミク #art',
		tab: 'illustrations',
		filter: 'popular_d',
	};
	const url = buildSearchUrl(input);
	assert.ok(url.startsWith('/search?'));
	const parsed = parseSearchRoute(new URLSearchParams(url.slice('/search?'.length)));
	assert.deepEqual(parsed, input);
});

test('withSearchTab resets filter when switching tabs and keeps it when selecting the active tab', () => {
	const current = {
		account: 'me@mastodon.social',
		q: 'svelte',
		tab: 'posts',
		filter: 'latest',
	};

	const unchanged = withSearchTab(current, 'posts');
	assert.equal(
		buildSearchUrl(unchanged),
		'/search?account=me%40mastodon.social&q=svelte&tab=posts&filter=latest',
	);

	const switched = withSearchTab(current, 'users');
	assert.deepEqual(switched, {
		account: 'me@mastodon.social',
		q: 'svelte',
		tab: 'users',
		filter: null,
	});
	assert.equal(
		buildSearchUrl(switched),
		'/search?account=me%40mastodon.social&q=svelte&tab=users',
	);
});
