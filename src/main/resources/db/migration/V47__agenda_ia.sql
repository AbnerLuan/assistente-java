-- Agenda (spec AG4, a IA marcando): (a) agenda_envio ganha evento_id (o efeito de um evento da agenda sai no máximo uma vez, DG4.7), o estado do envio e os tipos
-- 'resposta_da_agenda' e 'expirado'; o único antigo (compromisso, tipo, referência) passa a valer só para o envio sem evento; (b) atendimento_pedido.agenda_json (efeitos e métricas do laço,
-- DG4.11); (c) a camada "regras da agenda" no schema equipe (DG4.9), no molde das regras fixas da V34, com a versão 1 de semente e a função de leitura do que vale hoje.
--
-- Compatível com a imagem anterior: só colunas anuláveis (ou com padrão) e uma tabela nova que ela não lê, e o CHECK do tipo só ganha valores. A volta de 47 para 46 fica com o elo 47 -> 46
-- de deploy/vps/atualizar-java.sh.

ALTER TABLE agenda_envio ADD COLUMN evento_id bigint;
ALTER TABLE agenda_envio ADD COLUMN estado text NOT NULL DEFAULT 'enviada' CHECK (estado IN ('reservada', 'enviada', 'falhou', 'incerta', 'pulada'));
ALTER TABLE agenda_envio ADD CONSTRAINT agenda_envio_evento_fk FOREIGN KEY (tenant_id, evento_id) REFERENCES agenda_evento(tenant_id, id) ON DELETE CASCADE;
ALTER TABLE agenda_envio DROP CONSTRAINT agenda_envio_tipo_check;
ALTER TABLE agenda_envio ADD CONSTRAINT agenda_envio_tipo_check
  CHECK (tipo IN ('confirmacao', 'lembrete', 'oferta_da_espera', 'aprovado', 'aviso_da_equipe', 'resposta_da_agenda', 'expirado', 'efeitos_aplicados', 'aviso_do_limite'));
DROP INDEX ux_agenda_envio_compromisso;
CREATE UNIQUE INDEX ux_agenda_envio_compromisso ON agenda_envio(tenant_id, compromisso_id, tipo, referencia_inicio) WHERE compromisso_id IS NOT NULL AND evento_id IS NULL;
CREATE UNIQUE INDEX ux_agenda_envio_evento ON agenda_envio(tenant_id, evento_id, tipo) WHERE evento_id IS NOT NULL;

ALTER TABLE atendimento_pedido ADD COLUMN agenda_json text;

-- O rascunho da camada nova (o CHECK da V34 só conhecia as regras fixas e os segmentos)
ALTER TABLE equipe.ia_rascunho DROP CONSTRAINT ia_rascunho_camada_check;
ALTER TABLE equipe.ia_rascunho ADD CONSTRAINT ia_rascunho_camada_check
  CHECK (camada IN ('regras_fixas', 'regras_da_agenda') OR camada ~ '^segmento:[a-z0-9_]{1,40}$');

CREATE TABLE equipe.ia_regras_da_agenda_versao (
  versao        integer     PRIMARY KEY CHECK (versao >= 1),
  texto         text        NOT NULL CHECK (btrim(texto) <> ''),
  publicado_em  timestamptz NOT NULL,
  publicado_por bigint,
  motivo        text        NOT NULL CHECK (btrim(motivo) <> '')
);

ALTER TABLE equipe.ia_regras_da_agenda_versao ENABLE ROW LEVEL SECURITY;
ALTER TABLE equipe.ia_regras_da_agenda_versao FORCE ROW LEVEL SECURITY;
CREATE POLICY camada_da_equipe ON equipe.ia_regras_da_agenda_versao
  USING (equipe.app_camada_atual() = 'equipe') WITH CHECK (equipe.app_camada_atual() = 'equipe');
REVOKE ALL ON TABLE equipe.ia_regras_da_agenda_versao FROM PUBLIC;
REVOKE ALL ON TABLE equipe.ia_regras_da_agenda_versao FROM ${usuario_app};
GRANT SELECT, INSERT ON TABLE equipe.ia_regras_da_agenda_versao TO ${usuario_app};

SELECT set_config('app.camada', 'equipe', true);

INSERT INTO equipe.ia_regras_da_agenda_versao (versao, texto, publicado_em, publicado_por, motivo)
  VALUES (1, $ia$- Só ofereça horários devolvidos por agenda_horarios nesta conversa. Nunca invente nem calcule dia ou hora.
- Ofereça as opções e deixe a pessoa escolher. Se ela pedir dia e hora exatos, consulte; se estiverem livres, marque direto.
- Para marcar, você precisa do nome da pessoa. Se não souber, pergunte. O nome do WhatsApp não basta.
- Só diga que marcou, remarcou ou cancelou depois de a ferramenta devolver ok, e use o texto que ela devolveu.
- Se a ferramenta devolver erro com alternativas, ofereça as alternativas. Se devolver fora_do_prazo ou so_a_equipe, transfira com pre_agendamento.
- Sem horário que sirva, transfira como pré-agendamento.
- Serviço que você não pode marcar segue o pré-agendamento.
- Nunca pergunte nem comente assunto de saúde para escolher o serviço. Na dúvida sobre qual serviço, transfira.
- Em modo sugere, diga que o horário ficou reservado e que a equipe confirma em seguida.
- Marque um compromisso por vez. Você só vê e só mexe nos horários desta pessoa.
- Termine sempre com decidir.$ia$, now(), NULL, 'Carga inicial: regras da agenda v1');

SELECT set_config('app.camada', '', true);

GRANT USAGE, CREATE ON SCHEMA equipe TO ${usuario_resolvedor};

CREATE FUNCTION equipe.ia_regras_da_agenda_publicada() RETURNS TABLE (r_versao integer, r_texto text) LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
  SELECT v.versao, v.texto FROM equipe.ia_regras_da_agenda_versao v ORDER BY v.versao DESC LIMIT 1
$$;

ALTER FUNCTION equipe.ia_regras_da_agenda_publicada() OWNER TO ${usuario_resolvedor};
REVOKE CREATE ON SCHEMA equipe FROM ${usuario_resolvedor};
GRANT SELECT ON TABLE equipe.ia_regras_da_agenda_versao TO ${usuario_resolvedor};
REVOKE ALL ON FUNCTION equipe.ia_regras_da_agenda_publicada() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION equipe.ia_regras_da_agenda_publicada() TO ${usuario_app};
