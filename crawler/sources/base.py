from abc import ABC, abstractmethod
from typing import Any

class BaseCollector(ABC):
    """所有数据源采集器统一接口；具体来源必须先完成许可审查。"""
    source_code: str

    @abstractmethod
    def fetch(self) -> list[dict[str, Any]]:
        """获取原始记录。不得绕过登录、验证码、访问控制或平台限制。"""
        raise NotImplementedError

    @abstractmethod
    def normalize(self, raw_record: dict[str, Any]) -> dict[str, Any]:
        """统一字段格式。缺失值保持 None，禁止推测补齐坐标或设施状态。"""
        raise NotImplementedError
