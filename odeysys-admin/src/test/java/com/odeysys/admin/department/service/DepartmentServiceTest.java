package com.odeysys.admin.department.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.ContentIdRepository;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.common.repository.EnumValueRepository.EnumValue;
import com.odeysys.admin.department.dto.DepartmentApprovalRequest;
import com.odeysys.admin.department.dto.DepartmentDetails;
import com.odeysys.admin.department.dto.DepartmentRequest;
import com.odeysys.admin.department.dto.DepartmentRow;
import com.odeysys.admin.department.repository.DepartmentRepository;
import com.odeysys.admin.department.repository.DepartmentRepository.Department;
import com.odeysys.admin.department.repository.DepartmentRepository.Filter;
import com.odeysys.admin.department.repository.DepartmentRepository.Update;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DepartmentServiceTest {

    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final EnumValueRepository enumValues = mock(EnumValueRepository.class);
    private final ContentIdRepository contentIds = mock(ContentIdRepository.class);
    private final DepartmentService service = new DepartmentService(departments, enumValues, contentIds);

    private final AdminSessionUser superAdmin = user(1);
    private final AdminSessionUser companyStaff = user(2);
    private final AdminSessionUser branchStaff = user(4);

    private static AdminSessionUser user(int type) {
        return AdminSessionUser.builder().userId(9).userType(type).approvalId(7).siteId(1).build();
    }

    private static DepartmentRequest request(String name, Integer approvalStatus) {
        return new DepartmentRequest(name, List.of(1, 3), approvalStatus, "note");
    }

    private void stored(Integer status) {
        when(departments.findById(5)).thenReturn(Optional.of(new Department(5, "Sales", status, "ok")));
    }

    @BeforeEach
    void queues() {
        when(enumValues.findByType("QUEUE_STATUS"))
                .thenReturn(List.of(new EnumValue(1, "New Booking"), new EnumValue(3, "On Hold")));
    }

    @Test
    void searchReturnsOnePage() {
        Filter filter = new Filter("sal", 1, null);
        DepartmentRow row = new DepartmentRow("Sales", 5, 1, 1);
        when(departments.count(filter)).thenReturn(21L);
        when(departments.search(filter, 10, 20)).thenReturn(List.of(row));

        var result = service.search(superAdmin, "sal", 1, 3, 10);

        assertThat(result.total()).isEqualTo(21);
        assertThat(result.payload()).containsExactly(row);
    }

    @Test
    void searchWithoutAPositivePageAndSizeReturnsEverything() {
        Filter filter = new Filter(null, -1, null);
        when(departments.count(filter)).thenReturn(2L);

        service.search(superAdmin, null, -1, null, null);
        service.search(superAdmin, null, -1, 0, 10);
        service.search(superAdmin, null, -1, 1, 0);

        verify(departments, org.mockito.Mockito.times(3)).search(filter, null, 0);
    }

    @Test
    void companyStaffSearchOnlyWhatTheyApprove() {
        var result = service.search(companyStaff, null, 1, null, null);

        verify(departments).count(new Filter(null, 1, 9));
        assertThat(result.payload()).isEmpty();
    }

    @Test
    void anUnknownDepartmentHasOnlyNullFields() {
        assertThat(service.get(5)).isEqualTo(new DepartmentDetails(null, null, null));
    }

    @Test
    void theOwnNameIsNotADuplicate() {
        stored(1);
        when(departments.nameExists(anyString())).thenReturn(true);

        assertThat(service.isDuplicate("Sales", 5)).isFalse();
        assertThat(service.isDuplicate("Finance", 5)).isTrue();
        assertThat(service.isDuplicate("Sales", null)).isTrue();
    }

    @Test
    void addStoresKnownQueuesOnceAndTheApprover() {
        when(contentIds.next()).thenReturn(1126);

        service.add(branchStaff, new DepartmentRequest("Sales", Arrays.asList(1, 1, null, 99, 3), null, null));
        verify(departments).insert(1126, "Sales", 1, 7, 9);
        verify(departments).replaceQueues(1126, List.of(1, 3));

        service.add(superAdmin, request("Finance", null));
        verify(departments).insert(1126, "Finance", 1, 0, 9);
    }

    @Test
    void addRefusesATakenNameBeforeTakingAnId() {
        when(departments.nameExists("Sales")).thenReturn(true);

        assertThatThrownBy(() -> service.add(superAdmin, request("Sales", null)))
                .isInstanceOf(ConflictException.class).hasMessage("Department already exist");
        verify(contentIds, never()).next();
    }

    @Test
    void updateWithAnApprovalActivatesAndSigns() {
        stored(0);

        service.update(superAdmin, 5, request("Sales", 1));

        verify(departments).update(new Update(5, "Sales", 1, 1, "note", 9, 9));
        verify(departments).replaceQueues(5, List.of(1, 3));
    }

    @Test
    void aPendingUpdateDeactivatesAndOnlyCompanyStaffSignIt() {
        stored(1);

        service.update(superAdmin, 5, request("Sales", 0));
        verify(departments).update(new Update(5, "Sales", 0, 0, "note", null, 9));

        service.update(companyStaff, 5, request("Sales", 0));
        verify(departments).update(new Update(5, "Sales", 0, 0, "note", 9, 9));
    }

    @Test
    void updateRefusesATakenNameAndAMissingOrDeletedDepartment() {
        stored(1);
        when(departments.nameExists("Finance")).thenReturn(true);
        assertThatThrownBy(() -> service.update(superAdmin, 5, request("Finance", 1)))
                .isInstanceOf(ConflictException.class);

        stored(-1);
        assertThatThrownBy(() -> service.update(superAdmin, 5, request("Sales", 1)))
                .isInstanceOf(BadRequestException.class).hasMessage("There is something went wrong");
        assertThatThrownBy(() -> service.update(superAdmin, 6, request("Sales", 1)))
                .isInstanceOf(BadRequestException.class);
        verify(departments, never()).update(any());
    }

    @Test
    void approvalActivatesAndRejectionDeactivates() {
        stored(0);

        assertThat(service.approveOrReject(superAdmin, 5, new DepartmentApprovalRequest(1, " fine "))).isTrue();
        verify(departments).updateApproval(5, 1, 1, "fine", 9);

        assertThat(service.approveOrReject(superAdmin, 5, new DepartmentApprovalRequest(2, null))).isTrue();
        verify(departments).updateApproval(5, 2, 0, "", 9);
    }

    @Test
    void approvalNeedsADecisionAndADepartment() {
        assertThatThrownBy(() -> service.approveOrReject(superAdmin, 5, new DepartmentApprovalRequest(3, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.approveOrReject(superAdmin, 5, new DepartmentApprovalRequest(null, null)))
                .isInstanceOf(BadRequestException.class);

        stored(-1);
        assertThat(service.approveOrReject(superAdmin, 5, new DepartmentApprovalRequest(1, null))).isFalse();
    }

    @Test
    void changeStatusCannotDelete() {
        stored(1);

        service.changeStatus(5, 0);
        verify(departments).updateStatus(5, 0);

        assertThatThrownBy(() -> service.changeStatus(5, -1)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.changeStatus(5, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.changeStatus(6, 1))
                .isInstanceOf(NotFoundException.class).hasMessage("This Department is not found ");
    }

    @Test
    void deleteIsRefusedWhileStaffAreMapped() {
        stored(1);
        when(departments.hasStaff(5)).thenReturn(true);
        assertThatThrownBy(() -> service.delete(5)).isInstanceOf(ConflictException.class)
                .hasMessage("Department Mapped To Staff You Need To Delete The Staff First");
        verify(departments, never()).updateStatus(anyInt(), anyInt());

        when(departments.hasStaff(5)).thenReturn(false);
        service.delete(5);
        verify(departments).updateStatus(5, -1);
    }
}
