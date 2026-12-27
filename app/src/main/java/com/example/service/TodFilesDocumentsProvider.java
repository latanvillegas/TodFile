package com.example.service;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Point;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsProvider;
import java.io.FileNotFoundException;

/**
 * Local offline Storage Access Framework (SAF) {@link DocumentsProvider} exposing TodFiles
 * user storage roots inside Android's system file/folder/save-as picker sidebar.
 *
 * <p>Protected by signature-level {@code android.permission.MANAGE_DOCUMENTS} in
 * {@code AndroidManifest.xml}. All paths are strictly validated by {@link com.example.core.fs.SafePathGuard};
 * private app directories ({@code filesDir}, {@code cacheDir}, {@code todfiles_trash}) and restricted
 * {@code Android/data} / {@code Android/obb} trees are never exposed.
 */
public final class TodFilesDocumentsProvider extends DocumentsProvider {

    private Context requireCtx() throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null) {
            throw new FileNotFoundException("Provider context unavailable");
        }
        return ctx;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.queryRoots(requireCtx(), projection);
    }

    @Override
    public boolean isChildDocument(String parentDocumentId, String documentId) {
        Context ctx = getContext();
        if (ctx == null) return false;
        return TodFilesDocumentsProviderHelper.INSTANCE.isChildDocument(ctx, parentDocumentId, documentId);
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.queryDocument(requireCtx(), documentId, projection);
    }

    @Override
    public Cursor queryChildDocuments(
            String parentDocumentId,
            String[] projection,
            String sortOrder
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.queryChildDocuments(
                requireCtx(), parentDocumentId, projection);
    }

    @Override
    public Cursor querySearchDocuments(
            String rootId,
            String query,
            String[] projection
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.querySearchDocuments(
                requireCtx(), rootId, query, projection);
    }

    @Override
    public Cursor queryRecentDocuments(String rootId, String[] projection) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.queryRecentDocuments(
                requireCtx(), rootId, projection);
    }

    @Override
    public ParcelFileDescriptor openDocument(
            String documentId,
            String mode,
            CancellationSignal signal
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.openDocument(
                requireCtx(), documentId, mode, signal);
    }

    @Override
    public AssetFileDescriptor openDocumentThumbnail(
            String documentId,
            Point sizeHint,
            CancellationSignal signal
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.openDocumentThumbnail(
                requireCtx(), documentId, sizeHint, signal);
    }

    @Override
    public String createDocument(
            String parentDocumentId,
            String mimeType,
            String displayName
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.createDocument(
                requireCtx(), parentDocumentId, mimeType, displayName);
    }

    @Override
    public void deleteDocument(String documentId) throws FileNotFoundException {
        TodFilesDocumentsProviderHelper.INSTANCE.deleteDocument(requireCtx(), documentId);
    }

    @Override
    public String renameDocument(
            String documentId,
            String displayName
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.renameDocument(
                requireCtx(), documentId, displayName);
    }

    @Override
    public String copyDocument(
            String sourceDocumentId,
            String targetParentDocumentId
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.copyDocument(
                requireCtx(), sourceDocumentId, targetParentDocumentId);
    }

    @Override
    public String moveDocument(
            String sourceDocumentId,
            String sourceParentDocumentId,
            String targetParentDocumentId
    ) throws FileNotFoundException {
        return TodFilesDocumentsProviderHelper.INSTANCE.moveDocument(
                requireCtx(), sourceDocumentId, sourceParentDocumentId, targetParentDocumentId);
    }
}
