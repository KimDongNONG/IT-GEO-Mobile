# -*- coding: utf-8 -*-
"""1단계에서 검증한 추천 모듈(recommender_core)을 불러온다.

recommender_core/scripts 는 실험 폴더 ITGEO_SIM_202611_SKLEARN/scripts 의 파일을 '그대로 복사'한 것이다.
이 서비스 안에는 K-means 나 우선순위 규칙을 다시 쓰지 않는다. 여기서 하는 일은 두 가지뿐이다.
  1. 그 폴더를 import 경로에 넣고 visit_recommender 를 불러온다
  2. 복사본이 1단계 파일과 같은지 지문(sha256)으로 확인한다 (CORE_MANIFEST.json)
"""
import hashlib
import io
import json
import os
import sys

API_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CORE_ROOT = os.path.join(API_ROOT, 'recommender_core')
CORE_SCRIPTS = os.path.join(CORE_ROOT, 'scripts')
CORE_MANIFEST_PATH = os.path.join(CORE_ROOT, 'CORE_MANIFEST.json')

if CORE_SCRIPTS not in sys.path:
    sys.path.insert(0, CORE_SCRIPTS)

import common                # noqa: E402  (recommender_core/scripts)
import spatial_clustering    # noqa: E402
import visit_recommender     # noqa: E402


def file_sha256(path):
    digest = hashlib.sha256()
    with io.open(path, 'rb') as opened_file:
        digest.update(opened_file.read())
    return digest.hexdigest()


def read_manifest():
    with io.open(CORE_MANIFEST_PATH, encoding='utf-8') as manifest_file:
        return json.load(manifest_file)


def check_core_files():
    """복사본이 manifest 에 적힌 1단계 파일과 같은지 확인한다.

    → {'matches': True/False, 'changed_files': [...], 'source': '...'}"""
    manifest = read_manifest()
    changed_files = []
    for relative_path, expected_sha256 in sorted(manifest['files'].items()):
        actual_path = os.path.join(CORE_ROOT, relative_path.replace('/', os.sep))
        if not os.path.exists(actual_path) or file_sha256(actual_path) != expected_sha256:
            changed_files.append(relative_path)
    return {'matches': not changed_files, 'changed_files': changed_files, 'source': manifest['source']}


def load_core_config():
    """추천 설정 (K-means 설정, 반경, 하루 방문 수). 1단계 설정 파일을 그대로 읽는다."""
    return common.load_config()


def kmeans_in_use(core_config):
    """지금 실제로 쓰는 K-means 가 scikit-learn 인지와 그 설정."""
    kmeans_settings = spatial_clustering.settings_from_config(core_config)
    return {
        'backend': kmeans_settings.backend,
        'is_sklearn': kmeans_settings.backend == spatial_clustering.BACKEND_SKLEARN and spatial_clustering.sklearn_available(),
        'init': kmeans_settings.init,
        'n_init': kmeans_settings.n_init,
        'max_iter': kmeans_settings.max_iter,
        'random_state': kmeans_settings.random_state,
    }


def library_versions():
    return spatial_clustering.library_versions()
