-- Schema do backend em Python (migrações aplicadas pelo próprio app; versão 17). Gerado de um banco vazio de smoke.
-- Não editar à mão: regenerar a partir do repo Python.

CREATE TABLE admin (
  jid       TEXT PRIMARY KEY,
  criado_em TEXT NOT NULL
);

CREATE TABLE agente (
  id               INTEGER PRIMARY KEY,
  nome             TEXT NOT NULL UNIQUE,
  system_prompt    TEXT NOT NULL,
  modelo           TEXT NOT NULL,
  ferramentas_json TEXT NOT NULL DEFAULT '[]',
  ativo            INTEGER NOT NULL DEFAULT 1 CHECK (ativo IN (0, 1)),
  criado_em        TEXT NOT NULL,
  atualizado_em    TEXT NOT NULL
);

CREATE TABLE assistente_tecnica_mensagem (
  id             INTEGER PRIMARY KEY,
  fio_id         TEXT NOT NULL,
  usuario_id     INTEGER,
  login          TEXT NOT NULL,
  papel          TEXT NOT NULL CHECK (papel IN ('user','assistant')),
  texto          TEXT NOT NULL,
  fontes_json    TEXT,
  tokens_entrada INTEGER NOT NULL DEFAULT 0,
  tokens_saida   INTEGER NOT NULL DEFAULT 0,
  modelo         TEXT,
  criado_em      TEXT NOT NULL
);

CREATE TABLE atendimento_comando (
  id                  INTEGER PRIMARY KEY AUTOINCREMENT,
  numero_id           INTEGER NOT NULL REFERENCES numero(id) ON DELETE CASCADE,
  wa_msg_id           TEXT NOT NULL,
  jid                 TEXT NOT NULL,
  remetente           TEXT NOT NULL,
  origem              TEXT NOT NULL CHECK (origem IN ('corporativo','autorizado')),
  tipo                TEXT NOT NULL CHECK (tipo IN ('texto','audio','imagem','midia')),
  id_pedido           TEXT UNIQUE,
  desfecho            TEXT,
  erro                TEXT,
  http_status         INTEGER,
  gateway_mensagem_id TEXT,
  gateway_status      TEXT,
  resposta            TEXT CHECK (resposta IN ('enviando','enviada','falhou','nenhuma')),
  criado_em           TEXT NOT NULL,
  aceito_em           TEXT,
  retorno_em          TEXT,
  concluido_em        TEXT,
  UNIQUE (numero_id, wa_msg_id)
);

CREATE TABLE atendimento_config (
  numero_id               INTEGER PRIMARY KEY REFERENCES numero(id) ON DELETE CASCADE,
  modo                    TEXT NOT NULL DEFAULT 'desligado'
                          CHECK (modo IN ('desligado','sombra','ia_primeiro','humano_primeiro','so_fora_do_horario')),
  agente_id               INTEGER REFERENCES agente(id) ON DELETE SET NULL,
  limite_diario_usd       REAL DEFAULT 1.0,
  agrupamento_s           INTEGER NOT NULL DEFAULT 8,
  carencia_s              INTEGER NOT NULL DEFAULT 120,
  retorno_ia_min          INTEGER NOT NULL DEFAULT 30,
  horario_json            TEXT NOT NULL DEFAULT '{}',
  fuso                    TEXT NOT NULL DEFAULT 'America/Sao_Paulo',
  max_respostas_hora      INTEGER NOT NULL DEFAULT 30,
  max_turnos_ia           INTEGER NOT NULL DEFAULT 12,
  grupo_interno_jid       TEXT,
  alerta_sem_resposta_min INTEGER NOT NULL DEFAULT 10,
  mensagem_transferencia  TEXT NOT NULL DEFAULT 'Vou chamar um atendente para te ajudar, só um momento.',
  atualizado_em           TEXT NOT NULL
, ia_instrucoes TEXT, ia_base TEXT, ia_modelo TEXT, papel TEXT NOT NULL DEFAULT 'atendimento' CHECK (papel IN ('atendimento','comandos')), comandos_autorizados_json TEXT NOT NULL DEFAULT '[]');

CREATE TABLE atendimento_conversa (
  conversa_id             INTEGER PRIMARY KEY REFERENCES conversa(id) ON DELETE CASCADE,
  estado                  TEXT NOT NULL DEFAULT 'ia' CHECK (estado IN ('ia','humano','silenciada')),
  ultimo_cliente_em       TEXT,
  ultimo_humano_em        TEXT,
  ultima_ia_em            TEXT,
  responder_em            TEXT,
  geracao_iniciada_em     TEXT,
  aguardando_humano_desde TEXT,
  alertas_enviados        INTEGER NOT NULL DEFAULT 0,
  motivo_transferencia    TEXT,
  atualizado_em           TEXT NOT NULL
);

CREATE TABLE atendimento_envio_item (
  id            INTEGER PRIMARY KEY,
  lote_id       INTEGER NOT NULL REFERENCES atendimento_envio_lote(id) ON DELETE CASCADE,
  ordem         INTEGER NOT NULL,
  telefone      TEXT NOT NULL,
  jid           TEXT,
  conversa_id   INTEGER REFERENCES conversa(id) ON DELETE SET NULL,
  mensagem_id   INTEGER REFERENCES mensagem(id) ON DELETE SET NULL,
  estado        TEXT NOT NULL DEFAULT 'pendente'
                CHECK (estado IN ('pendente','enviando','enviado','falhou','incerto','pulado','cancelado')),
  motivo        TEXT,
  tentativas    INTEGER NOT NULL DEFAULT 0,
  wa_msg_id     TEXT,
  reservado_em  TEXT,
  enviado_em    TEXT,
  atualizado_em TEXT NOT NULL,
  UNIQUE (lote_id, telefone)
);

CREATE TABLE atendimento_envio_lote (
  id               INTEGER PRIMARY KEY AUTOINCREMENT,
  chave            TEXT NOT NULL UNIQUE,
  numero_id        INTEGER NOT NULL REFERENCES numero(id) ON DELETE CASCADE,
  nome             TEXT,
  texto            TEXT NOT NULL,
  intervalo_min_s  INTEGER NOT NULL,
  intervalo_max_s  INTEGER NOT NULL,
  janela_inicio    TEXT NOT NULL,
  janela_fim       TEXT NOT NULL,
  estado           TEXT NOT NULL CHECK (estado IN ('em_andamento','pausado','cancelado','concluido')),
  pausa_motivo     TEXT,
  proximo_envio_em TEXT,
  falhas_seguidas  INTEGER NOT NULL DEFAULT 0,
  usuario_id       INTEGER,
  login            TEXT NOT NULL,
  aceite_em        TEXT NOT NULL,
  criado_em        TEXT NOT NULL,
  atualizado_em    TEXT NOT NULL,
  encerrado_em     TEXT
);

CREATE TABLE atendimento_envio_painel (
  chave        TEXT PRIMARY KEY,
  conversa_id  INTEGER NOT NULL REFERENCES conversa(id) ON DELETE CASCADE,
  numero_id    INTEGER NOT NULL,
  texto_sha256 TEXT NOT NULL,
  usuario_id   INTEGER,
  login        TEXT NOT NULL,
  estado       TEXT NOT NULL CHECK (estado IN ('enviando','enviado','incerto')),
  wa_msg_id    TEXT,
  mensagem_id  INTEGER REFERENCES mensagem(id) ON DELETE SET NULL,
  criado_em    TEXT NOT NULL,
  concluido_em TEXT
);

CREATE TABLE atendimento_evento (
  id          INTEGER PRIMARY KEY,
  conversa_id INTEGER NOT NULL REFERENCES conversa(id) ON DELETE CASCADE,
  tipo        TEXT NOT NULL,
  de          TEXT,
  para        TEXT,
  origem      TEXT NOT NULL,
  dados_json  TEXT NOT NULL DEFAULT '{}',
  criado_em   TEXT NOT NULL
);

CREATE TABLE atendimento_pedido (
  id                    INTEGER PRIMARY KEY,
  pedido_id             TEXT NOT NULL UNIQUE,
  conversa_id           INTEGER NOT NULL REFERENCES conversa(id) ON DELETE CASCADE,
  modo                  TEXT NOT NULL CHECK (modo IN ('sombra','real')),
  ultima_msg_cliente_id INTEGER REFERENCES mensagem(id) ON DELETE SET NULL,
  novas_a_partir_de_id  INTEGER REFERENCES mensagem(id) ON DELETE SET NULL,
  iniciado_em           TEXT NOT NULL,
  concluido_em          TEXT,
  duracao_ms            INTEGER,
  http_status           INTEGER,
  acao                  TEXT CHECK (acao IN ('responder','nao_responder','transferir')),
  mensagens_json        TEXT,
  motivo                TEXT,
  mensagem_cliente      TEXT,
  erro                  TEXT,
  enviadas              INTEGER NOT NULL DEFAULT 0,
  descartada_motivo     TEXT,
  resposta_atendente    TEXT,
  respondida_em         TEXT,
  avaliacao             TEXT CHECK (avaliacao IN ('boa','aceitavel','ruim')),
  avaliacao_nota        TEXT
, provedor TEXT NOT NULL DEFAULT 'empresa' CHECK (provedor IN ('empresa','nuvem')), transporte TEXT NOT NULL DEFAULT 'sincrono' CHECK (transporte IN ('sincrono','gateway')), gateway_mensagem_id TEXT, gateway_status TEXT, aceito_em TEXT, retorno_em TEXT);

CREATE TABLE bloqueio_contato (
  numero_id INTEGER NOT NULL REFERENCES numero(id) ON DELETE CASCADE,
  jid       TEXT NOT NULL,
  motivo    TEXT,
  criado_em TEXT NOT NULL,
  PRIMARY KEY (numero_id, jid)
);

CREATE TABLE central_lembrete (
  pendencia_id INTEGER NOT NULL,
  lembrar_em   TEXT NOT NULL,
  conversa_id  INTEGER,
  reservado_em TEXT NOT NULL,
  enviado_em   TEXT,
  marcado_em   TEXT,
  PRIMARY KEY (pendencia_id, lembrar_em)
);

CREATE TABLE central_revisao (
  competencia  TEXT NOT NULL,
  gerada_em    TEXT NOT NULL,
  conversa_id  INTEGER,
  reservado_em TEXT NOT NULL,
  enviado_em   TEXT,
  marcado_em   TEXT,
  PRIMARY KEY (competencia, gerada_em)
);

CREATE TABLE "conversa" (
  id                   INTEGER PRIMARY KEY AUTOINCREMENT,
  numero_id            INTEGER NOT NULL REFERENCES numero(id),
  jid                  TEXT NOT NULL,
  apelido              TEXT,
  tipo_jid             TEXT NOT NULL CHECK (tipo_jid IN ('individual', 'grupo')),
  destino_tipo         TEXT,
  destino_id           INTEGER,
  destino_modulo       TEXT,
  autorizada           INTEGER NOT NULL DEFAULT 0 CHECK (autorizada IN (0, 1)),
  responder_sempre     INTEGER NOT NULL DEFAULT 0 CHECK (responder_sempre IN (0, 1)),
  contexto_desde_id    INTEGER NOT NULL DEFAULT 0,
  extraido_ate_id      INTEGER NOT NULL DEFAULT 0,
  criada_em            TEXT NOT NULL,
  ultima_mensagem_em   TEXT,
  limite_diario_usd    REAL,
  limite_avisado_em    TEXT,
  janela_desde_id      INTEGER NOT NULL DEFAULT 0,
  resumo               TEXT,
  resumo_atualizado_em TEXT,
  resumo_versao        INTEGER NOT NULL DEFAULT 0,
  UNIQUE (numero_id, jid),
  CHECK (
    (destino_tipo IS NULL AND destino_id IS NULL AND destino_modulo IS NULL)
    OR (destino_tipo IS 'MODULO' AND destino_id IS NULL AND destino_modulo IS NOT NULL)
    OR (destino_tipo IS NOT NULL AND destino_tipo IS NOT 'MODULO' AND destino_id IS NOT NULL
        AND destino_modulo IS NULL)
  )
);

CREATE TABLE "fato" (
  id          INTEGER PRIMARY KEY,
  conversa_id INTEGER NOT NULL REFERENCES conversa(id) ON DELETE CASCADE,
  jid         TEXT NOT NULL,
  texto       TEXT NOT NULL,
  origem      TEXT NOT NULL CHECK (origem IN ('auto', 'manual')),
  criado_em   TEXT NOT NULL
);

CREATE TABLE "lembrete" (
  id           INTEGER PRIMARY KEY,
  conversa_id  INTEGER NOT NULL REFERENCES conversa(id) ON DELETE CASCADE,
  jid          TEXT NOT NULL,
  texto        TEXT NOT NULL,
  disparar_em  TEXT NOT NULL,
  disparado_em TEXT,
  cancelado    INTEGER NOT NULL DEFAULT 0 CHECK (cancelado IN (0, 1))
);

CREATE TABLE log_servidor (
  id         INTEGER PRIMARY KEY,
  criado_em  TEXT NOT NULL,
  nivel      TEXT NOT NULL CHECK (nivel IN ('INFO','WARNING','ERROR','CRITICAL')),
  origem     TEXT NOT NULL,
  mensagem   TEXT NOT NULL,
  traceback  TEXT
);

CREATE TABLE "mensagem" (
  id          INTEGER PRIMARY KEY,
  conversa_id INTEGER NOT NULL REFERENCES conversa(id) ON DELETE CASCADE,
  jid         TEXT NOT NULL,
  papel       TEXT NOT NULL CHECK (papel IN ('user','assistant','atendente')),
  autor_jid   TEXT,
  autor_nome  TEXT,
  conteudo    TEXT NOT NULL,
  criado_em   TEXT,
  wa_msg_id   TEXT
, pedido_id INTEGER REFERENCES atendimento_pedido(id) ON DELETE SET NULL);

CREATE TABLE mensagem_enviada (
  numero_id   INTEGER NOT NULL REFERENCES numero(id) ON DELETE CASCADE,
  wa_msg_id   TEXT NOT NULL,
  conversa_id INTEGER REFERENCES conversa(id) ON DELETE SET NULL,
  enviada_em  TEXT NOT NULL,
  PRIMARY KEY (numero_id, wa_msg_id)
);

CREATE TABLE meta (
  chave TEXT PRIMARY KEY,
  valor TEXT
);

CREATE TABLE numero (
  id                    INTEGER PRIMARY KEY AUTOINCREMENT,
  instancia             TEXT NOT NULL UNIQUE,
  apelido               TEXT NOT NULL,
  telefone              TEXT,
  bot_lid               TEXT,
  status                TEXT NOT NULL DEFAULT 'desconhecido'
                        CHECK (status IN ('desconhecido', 'conectado', 'conectando', 'desconectado')),
  status_em             TEXT,
  principal             INTEGER NOT NULL DEFAULT 0 CHECK (principal IN (0, 1)),
  destino_padrao_tipo   TEXT,
  destino_padrao_id     INTEGER,
  destino_padrao_modulo TEXT,
  ativo                 INTEGER NOT NULL DEFAULT 1 CHECK (ativo IN (0, 1)),
  criado_em             TEXT NOT NULL
);

CREATE TABLE painel_auditoria (
  id         INTEGER PRIMARY KEY,
  usuario_id INTEGER,
  login      TEXT NOT NULL,
  metodo     TEXT NOT NULL,
  rota       TEXT NOT NULL,
  alvo       TEXT,
  status     INTEGER NOT NULL,
  criado_em  TEXT NOT NULL
);

CREATE TABLE painel_passe_usado (
  jti      TEXT PRIMARY KEY,
  usado_em TEXT NOT NULL
);

CREATE TABLE painel_permissao (
  usuario_id INTEGER NOT NULL REFERENCES painel_usuario(id) ON DELETE CASCADE,
  funcao     TEXT NOT NULL,
  nivel      TEXT NOT NULL CHECK (nivel IN ('ver','editar')),
  PRIMARY KEY (usuario_id, funcao)
);

CREATE TABLE painel_usuario (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  login           TEXT NOT NULL UNIQUE,
  nome            TEXT NOT NULL,
  senha_hash      TEXT NOT NULL,
  ativo           INTEGER NOT NULL DEFAULT 1,
  versao_sessao   INTEGER NOT NULL DEFAULT 1,
  trocar_senha    INTEGER NOT NULL DEFAULT 1,
  criado_em       TEXT NOT NULL,
  atualizado_em   TEXT NOT NULL,
  ultimo_login_em TEXT
);

CREATE TABLE "perfil" (
  conversa_id   INTEGER PRIMARY KEY REFERENCES conversa(id) ON DELETE CASCADE,
  jid           TEXT NOT NULL,
  conteudo_md   TEXT NOT NULL,
  atualizado_em TEXT NOT NULL
);

CREATE TABLE schema_migracao (versao INTEGER PRIMARY KEY, nome TEXT NOT NULL, aplicada_em TEXT NOT NULL);

CREATE TABLE servico (
  id           INTEGER PRIMARY KEY,
  nome         TEXT NOT NULL UNIQUE,
  webhook_url  TEXT NOT NULL,
  headers_json TEXT NOT NULL DEFAULT '{}',
  ativo        INTEGER NOT NULL DEFAULT 1 CHECK (ativo IN (0, 1)),
  criado_em    TEXT NOT NULL
, permite_rede_interna INTEGER NOT NULL DEFAULT 0 CHECK (permite_rede_interna IN (0, 1)));

CREATE TABLE "uso" (
  id                   INTEGER PRIMARY KEY,
  jid                  TEXT NOT NULL,
  agente_id            INTEGER,
  modelo               TEXT NOT NULL,
  tipo                 TEXT NOT NULL
                       CHECK (tipo IN ('resposta','extracao','resumo','atendimento_sombra','atendimento_resposta')),
  tokens_entrada       INTEGER NOT NULL DEFAULT 0,
  tokens_cache_lido    INTEGER NOT NULL DEFAULT 0,
  tokens_cache_gravado INTEGER NOT NULL DEFAULT 0,
  tokens_saida         INTEGER NOT NULL DEFAULT 0,
  buscas_web           INTEGER NOT NULL DEFAULT 0,
  custo_usd            REAL NOT NULL,
  criado_em            TEXT NOT NULL,
  conversa_id          INTEGER
);

CREATE TABLE webhook_evento (
  numero_id   INTEGER NOT NULL REFERENCES numero(id) ON DELETE CASCADE,
  wa_msg_id   TEXT NOT NULL,
  recebido_em TEXT NOT NULL,
  PRIMARY KEY (numero_id, wa_msg_id)
);

CREATE INDEX idx_central_lembrete_marcado ON central_lembrete(marcado_em);

CREATE INDEX idx_central_lembrete_reservado ON central_lembrete(reservado_em);

CREATE INDEX idx_central_revisao_marcado ON central_revisao(marcado_em);

CREATE INDEX idx_mensagem_pedido ON mensagem(pedido_id) WHERE pedido_id IS NOT NULL;

CREATE INDEX ix_assistente_tecnica_criado ON assistente_tecnica_mensagem(criado_em);

CREATE INDEX ix_assistente_tecnica_fio ON assistente_tecnica_mensagem(usuario_id, fio_id);

CREATE INDEX ix_atend_evento_conversa ON atendimento_evento(conversa_id, id);

CREATE INDEX ix_atend_responder ON atendimento_conversa(responder_em) WHERE responder_em IS NOT NULL;

CREATE INDEX ix_atendimento_envio_item_enviado ON atendimento_envio_item(enviado_em);

CREATE INDEX ix_atendimento_envio_item_fila ON atendimento_envio_item(lote_id, estado, ordem);

CREATE INDEX ix_atendimento_envio_item_mensagem ON atendimento_envio_item(mensagem_id);

CREATE INDEX ix_atendimento_envio_lote_estado ON atendimento_envio_lote(estado, proximo_envio_em);

CREATE INDEX ix_atendimento_envio_lote_numero ON atendimento_envio_lote(numero_id, estado);

CREATE INDEX ix_atendimento_envio_painel_conversa ON atendimento_envio_painel(conversa_id);

CREATE INDEX ix_atendimento_envio_painel_mensagem ON atendimento_envio_painel(mensagem_id);

CREATE INDEX ix_atendimento_envio_painel_numero ON atendimento_envio_painel(numero_id, criado_em);

CREATE INDEX ix_auditoria_criado_em ON painel_auditoria(criado_em);

CREATE INDEX ix_auditoria_usuario ON painel_auditoria(usuario_id, id);

CREATE INDEX ix_comando_remetente ON atendimento_comando(numero_id, remetente, criado_em);

CREATE INDEX ix_conversa_destino ON conversa(destino_tipo, destino_id);

CREATE INDEX ix_fato_conversa ON fato(conversa_id, id);

CREATE INDEX ix_lembrete_conversa ON lembrete(conversa_id);

CREATE INDEX ix_lembrete_pendente ON lembrete(disparar_em)
  WHERE disparado_em IS NULL AND cancelado = 0;

CREATE INDEX ix_log_servidor_criado ON log_servidor(criado_em);

CREATE INDEX ix_log_servidor_nivel ON log_servidor(nivel, id);

CREATE INDEX ix_mensagem_conversa ON mensagem(conversa_id, id);

CREATE INDEX ix_mensagem_enviada_conversa ON mensagem_enviada(conversa_id);

CREATE INDEX ix_mensagem_enviada_em ON mensagem_enviada(enviada_em);

CREATE INDEX ix_mensagem_enviada_wa_msg_id ON mensagem_enviada(wa_msg_id);

CREATE INDEX ix_pedido_conversa ON atendimento_pedido(conversa_id, id);

CREATE INDEX ix_uso_conversa_dia ON uso(conversa_id, criado_em);

CREATE INDEX ix_uso_criado ON uso(criado_em);

CREATE INDEX ix_uso_jid ON uso(jid, criado_em);

CREATE INDEX ix_webhook_evento_recebido ON webhook_evento(recebido_em);

CREATE UNIQUE INDEX ux_config_um_comandos ON atendimento_config(papel) WHERE papel = 'comandos';

CREATE UNIQUE INDEX ux_numero_principal ON numero(principal) WHERE principal = 1;

CREATE UNIQUE INDEX ux_pedido_em_aberto ON atendimento_pedido(conversa_id) WHERE concluido_em IS NULL;
