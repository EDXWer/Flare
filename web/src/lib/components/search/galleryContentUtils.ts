export type GalleryContentDisplayMode = 'Auto' | 'Show' | 'Hide';

export type GalleryRichText = {
	isEmpty: boolean;
};

export type GalleryTranslatableText<T extends GalleryRichText = GalleryRichText> = {
	original: T;
	translation?: T | null;
};

export type GalleryPostTextSource<T extends GalleryRichText = GalleryRichText> = {
	translationDisplayState: string;
	content: GalleryTranslatableText<T>;
	contentWarning?: GalleryTranslatableText<T> | null;
};

function visibleTranslatableText<T extends GalleryRichText>(
	text: GalleryTranslatableText<T>,
	isTranslated: boolean,
): T {
	return isTranslated && text.translation ? text.translation : text.original;
}

export function shouldShowGalleryContent(
	display: GalleryContentDisplayMode,
	preferred: boolean,
): boolean {
	switch (display) {
		case 'Show':
			return true;
		case 'Hide':
			return false;
		case 'Auto':
			return preferred;
	}
}

export function resolveGalleryPostText<T extends GalleryRichText>(
	post: GalleryPostTextSource<T>,
	expandContentWarning: boolean,
): T {
	const isTranslated = post.translationDisplayState === 'Translated';
	const bodyText = visibleTranslatableText(post.content, isTranslated);
	const cwText = post.contentWarning
		? visibleTranslatableText(post.contentWarning, isTranslated)
		: null;
	if (cwText && !cwText.isEmpty && (!expandContentWarning || bodyText.isEmpty)) {
		return cwText;
	}
	return bodyText;
}
