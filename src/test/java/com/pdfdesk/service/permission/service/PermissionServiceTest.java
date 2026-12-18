package com.pdfdesk.service.permission.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.common.ForbiddenException;
import com.pdfdesk.service.document.model.Document;
import com.pdfdesk.service.permission.model.DocumentPermissionGrant;
import com.pdfdesk.service.permission.model.DocumentRole;
import com.pdfdesk.service.permission.repository.DocumentPermissionRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PermissionServiceTest {
  private static final String OWNER_ID = "owner";
  private static final String USER_ID = "alice";
  private static final String DOC_ID = "doc-1";

  @Mock private DocumentPermissionRepository permissionRepository;

  @InjectMocks private PermissionService permissionService;

  private Document document;

  @BeforeEach
  void setUp() {
    document = new Document();
    document.setId(DOC_ID);
    document.setOwnerUserId(OWNER_ID);
  }

  private static DocumentPermissionGrant grant(String userId, DocumentRole role) {
    DocumentPermissionGrant grant = new DocumentPermissionGrant();
    grant.setDocumentId(DOC_ID);
    grant.setPrincipal("USER#" + userId);
    grant.setRole(role);
    return grant;
  }

  @Test
  void ownerResolvesToOwnerWithoutHittingTheRepository() {
    assertThat(permissionService.resolveRole(OWNER_ID, document)).isEqualTo(DocumentRole.OWNER);
    verifyNoInteractions(permissionRepository);
  }

  @Test
  void resolvesTheHighestRoleGrantedToTheUser() {
    when(permissionRepository.findByDocumentId(DOC_ID))
        .thenReturn(
            List.of(
                grant(USER_ID, DocumentRole.VIEWER),
                grant(USER_ID, DocumentRole.EDITOR),
                grant("bob", DocumentRole.OWNER)));

    assertThat(permissionService.resolveRole(USER_ID, document)).isEqualTo(DocumentRole.EDITOR);
  }

  @Test
  void cachesTheResolvedRole() {
    when(permissionRepository.findByDocumentId(DOC_ID))
        .thenReturn(List.of(grant(USER_ID, DocumentRole.VIEWER)));

    permissionService.resolveRole(USER_ID, document);
    permissionService.resolveRole(USER_ID, document);

    verify(permissionRepository, times(1)).findByDocumentId(DOC_ID);
  }

  @Test
  void upsertingAGrantEvictsTheCachedRole() {
    when(permissionRepository.findByDocumentId(DOC_ID))
        .thenReturn(List.of(grant(USER_ID, DocumentRole.VIEWER)))
        .thenReturn(List.of(grant(USER_ID, DocumentRole.EDITOR)));

    assertThat(permissionService.resolveRole(USER_ID, document)).isEqualTo(DocumentRole.VIEWER);
    permissionService.upsertUserGrant(OWNER_ID, DOC_ID, USER_ID, DocumentRole.EDITOR);

    verify(permissionRepository).upsert(any(DocumentPermissionGrant.class));
    assertThat(permissionService.resolveRole(USER_ID, document)).isEqualTo(DocumentRole.EDITOR);
  }

  @Test
  void requireCanReadRejectsAUserWithNoGrant() {
    when(permissionRepository.findByDocumentId(DOC_ID)).thenReturn(List.of());

    assertThatThrownBy(() -> permissionService.requireCanRead(USER_ID, document))
        .isInstanceOf(ForbiddenException.class);
  }

  @Test
  void requireAtLeastEditorRejectsAViewerButAcceptsAnEditor() {
    when(permissionRepository.findByDocumentId(DOC_ID))
        .thenReturn(
            List.of(grant(USER_ID, DocumentRole.VIEWER), grant("bob", DocumentRole.EDITOR)));

    assertThatThrownBy(() -> permissionService.requireAtLeastEditor(USER_ID, document))
        .isInstanceOf(ForbiddenException.class);
    assertThatCode(() -> permissionService.requireAtLeastEditor("bob", document))
        .doesNotThrowAnyException();
  }
}
