import assert from 'node:assert/strict';
import test from 'node:test';
import {
	resolveGalleryPostText,
	shouldShowGalleryContent,
} from '../src/lib/components/search/galleryContentUtils.ts';

function text(raw, isEmpty = raw.length === 0) {
	return { raw, isEmpty };
}

test('shouldShowGalleryContent resolves Auto, Show, and Hide against preferred flag', () => {
	assert.equal(shouldShowGalleryContent('Auto', false), false);
	assert.equal(shouldShowGalleryContent('Auto', true), true);
	assert.equal(shouldShowGalleryContent('Show', false), true);
	assert.equal(shouldShowGalleryContent('Show', true), true);
	assert.equal(shouldShowGalleryContent('Hide', true), false);
	assert.equal(shouldShowGalleryContent('Hide', false), false);
});

test('resolveGalleryPostText returns CW text when collapsed and respects translation state', () => {
	const cwOriginal = text('Content warning');
	const cwTranslated = text('内容警告');
	const bodyOriginal = text('Body text');
	const bodyTranslated = text('正文内容');

	const untranslated = {
		translationDisplayState: 'Hidden',
		contentWarning: { original: cwOriginal, translation: cwTranslated },
		content: { original: bodyOriginal, translation: bodyTranslated },
	};
	assert.equal(resolveGalleryPostText(untranslated, false), cwOriginal);

	const translated = {
		translationDisplayState: 'Translated',
		contentWarning: { original: cwOriginal, translation: cwTranslated },
		content: { original: bodyOriginal, translation: bodyTranslated },
	};
	assert.equal(resolveGalleryPostText(translated, false), cwTranslated);

	const translatedWithoutCwTranslation = {
		translationDisplayState: 'Translated',
		contentWarning: { original: cwOriginal, translation: null },
		content: { original: bodyOriginal, translation: bodyTranslated },
	};
	assert.equal(resolveGalleryPostText(translatedWithoutCwTranslation, false), cwOriginal);
});

test('resolveGalleryPostText returns body text when CW is expanded and body is non-empty', () => {
	const cwOriginal = text('Content warning');
	const bodyOriginal = text('Body text');
	const bodyTranslated = text('正文内容');

	const untranslated = {
		translationDisplayState: 'Hidden',
		contentWarning: { original: cwOriginal, translation: null },
		content: { original: bodyOriginal, translation: bodyTranslated },
	};
	assert.equal(resolveGalleryPostText(untranslated, true), bodyOriginal);

	const translated = {
		translationDisplayState: 'Translated',
		contentWarning: { original: cwOriginal, translation: null },
		content: { original: bodyOriginal, translation: bodyTranslated },
	};
	assert.equal(resolveGalleryPostText(translated, true), bodyTranslated);
});

test('resolveGalleryPostText falls back to CW text when CW is expanded and body is empty', () => {
	const cwOriginal = text('Pixiv illustration title');
	const cwTranslated = text('Pixiv 插画标题');
	const emptyBody = text('');

	const post = {
		translationDisplayState: 'Hidden',
		contentWarning: { original: cwOriginal, translation: cwTranslated },
		content: { original: emptyBody, translation: null },
	};
	assert.equal(resolveGalleryPostText(post, true), cwOriginal);

	const translatedPost = {
		translationDisplayState: 'Translated',
		contentWarning: { original: cwOriginal, translation: cwTranslated },
		content: { original: emptyBody, translation: null },
	};
	assert.equal(resolveGalleryPostText(translatedPost, true), cwTranslated);
});

test('resolveGalleryPostText returns body text when CW is absent or empty', () => {
	const bodyOriginal = text('Plain caption');
	const emptyCw = text('');

	assert.equal(
		resolveGalleryPostText(
			{
				translationDisplayState: 'Hidden',
				contentWarning: null,
				content: { original: bodyOriginal, translation: null },
			},
			false,
		),
		bodyOriginal,
	);
	assert.equal(
		resolveGalleryPostText(
			{
				translationDisplayState: 'Hidden',
				contentWarning: { original: emptyCw, translation: null },
				content: { original: bodyOriginal, translation: null },
			},
			false,
		),
		bodyOriginal,
	);
});
