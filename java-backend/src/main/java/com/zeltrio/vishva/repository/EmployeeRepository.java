package com.zeltrio.vishva.repository;

import com.zeltrio.vishva.model.Employee;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {
    Optional<Employee> findByPhoneAndActiveTrue(String phone);
    Optional<Employee> findByCrmUserIdAndActiveTrue(String crmUserId);
    List<Employee> findByAssignedDeskIgnoreCaseAndActiveTrue(String assignedDesk);
    List<Employee> findByRoleAndActiveTrue(String role);
    List<Employee> findAllByOrderByAssignedDeskAscNameAsc();
}
