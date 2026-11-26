package com.campus.trade.repo;

import com.campus.trade.domain.AuditRecord;
import org.springframework.data.jpa.repository.JpaRepository;

/** 审核记录数据访问；目前只用 JpaRepository 自带的保存/查询。 */
public interface AuditRepository extends JpaRepository<AuditRecord, String>
{
    
}