from functools import lru_cache
from pathlib import Path

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file='.env', extra='ignore')
    database_url: str = 'sqlite:///./data/plantlight.db'
    jwt_secret: str = Field(min_length=32)
    access_token_expire_minutes: int = Field(default=60, ge=1, le=1440)
    cors_origins: list[str] = []

    @field_validator('jwt_secret')
    @classmethod
    def reject_placeholder(cls, value: str) -> str:
        if value.startswith('replace-with-'):
            raise ValueError('Run python scripts/init_env.py to generate JWT_SECRET')
        return value


@lru_cache
def get_settings() -> Settings:
    return Settings()


class AlgorithmSettings(BaseSettings):
    """Read .env as well as process environment; process values take precedence."""
    model_config = SettingsConfigDict(env_file=Path(__file__).resolve().parents[1] / '.env', extra='ignore')
    dli_callable: str = ''
    direction_callable: str = ''
    recommendation_callable: str = ''
    algorithm_dir: str = ''
    dli_cache_version: str = 'e677d41-split-light'
    algorithm_persistent: bool = True
    algorithm_timeout_seconds: float = Field(default=900, ge=0.05, le=3600)
    algorithm_num_threads: int = Field(default=1, ge=1, le=32)
    sky_model_preload: bool = True


def get_algorithm_settings() -> AlgorithmSettings:
    return AlgorithmSettings()
