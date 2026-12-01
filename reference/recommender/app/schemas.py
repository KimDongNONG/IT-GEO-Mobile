# -*- coding: utf-8 -*-
"""요청 · 응답의 모양 (Spring MVC 와 주고받는 JSON 약속).

요청은 1단계 추천 함수 recommend_visit_list(request) 의 입력과 같은 이름을 쓴다.
다른 점은 한 가지다 : revisit_due 를 비워 보낼 수 있다 (실제 DB 에는 재방문 예정일이 없기 때문).
"""
import datetime
from typing import List, Optional

from pydantic import BaseModel, ConfigDict, Field


class StartPoint(BaseModel):
    """출발 위치 (보통 구청)."""
    model_config = ConfigDict(extra='forbid')

    name: Optional[str] = Field(default='출발점', max_length=50)
    lat: float = Field(ge=33.0, le=39.0, description='위도 (대한민국 범위)')
    lng: float = Field(ge=124.0, le=132.0, description='경도 (대한민국 범위)')


class RecommendOptions(BaseModel):
    """추천 숫자. 비우면 1단계 설정 파일 값 (방문 5곳, 반경 1000m, 고득점 90점)."""
    model_config = ConfigDict(extra='forbid')

    visit_count: Optional[int] = Field(default=None, ge=1, le=20, description='추천할 건물 수')
    radius_m: Optional[float] = Field(default=None, gt=0, le=10000, description='1순위 건물 기준 반경 (미터)')
    high_score: Optional[int] = Field(default=None, ge=0, le=100, description='반경 안에서 먼저 볼 점수 기준')


class Candidate(BaseModel):
    """후보 건물 1동. Spring MVC 가 DB 에서 조회해 보낸다."""
    model_config = ConfigDict(extra='forbid')

    bld_id: str = Field(min_length=1, max_length=40)
    lat: float = Field(ge=33.0, le=39.0)
    lng: float = Field(ge=124.0, le=132.0)
    saved_score: int = Field(ge=0, le=100, description='보관함에 저장할 때의 환산 점수')
    saved_raw_score: Optional[float] = Field(default=None, description='저장할 때의 계산 점수 (동점일 때만 씀. 없어도 됨)')
    absent_count: int = Field(ge=0, le=1000, description='지금까지 부재였던 횟수 (visit_history 에서 계산)')
    revisit_needed: bool = Field(default=False, description='가장 최근 방문이 부재라서 다시 가야 하는가')
    revisit_due: Optional[bool] = Field(default=None, description='재방문할 때가 됐는가. 근거(재방문 예정일)가 없으면 비운다')


class RecommendRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')

    request_id: Optional[str] = Field(default=None, max_length=100)
    target_date: datetime.date = Field(description='추천 기준일 (방문 예정일) yyyy-MM-dd')
    start_point: StartPoint
    options: Optional[RecommendOptions] = None
    candidates: List[Candidate]


class ErrorBody(BaseModel):
    """오류 응답의 모양. Spring MVC 는 code 로 종류를 구분한다."""
    code: str
    message: str
    details: List[str] = []


class ErrorResponse(BaseModel):
    error: ErrorBody
