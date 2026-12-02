-- Agenda (spec AG5, confirmação, lembrete e faltas): (a) agenda_envio_numero guarda por número o espaçamento aleatório entre duas mensagens ativas da agenda (45 a 180 s, no banco, como a
-- retomada_config) e as falhas seguidas; (b) agenda_aviso_do_dia reserva o aviso à equipe de cada dia (uma vez por dia por número); (c) agenda.aviso_sem_confirmacao_hora; (d) agenda_envio.motivo,
-- o código de por que um envio ficou 'pulada'; (e) a versão 2 das regras da agenda (confirmação pedida), publicada por cima da vigente.
--
-- Compatível com a imagem anterior: só tabelas novas que ela não lê, colunas anuláveis ou com padrão e uma linha nova de regras (a imagem anterior lê a última versão como qualquer texto). A volta
-- de 48 para 47 fica com o elo 48 -> 47 de deploy/vps/atualizar-java.sh.

CREATE TABLE agenda_envio_numero (
  tenant_id        bigint      NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  numero_id        bigint      NOT NULL,
  proximo_envio_em timestamptz,
  falhas_seguidas  integer     NOT NULL DEFAULT 0 CHECK (falhas_seguidas >= 0),
  pausado_ate      timestamptz,
  PRIMARY KEY (tenant_id, numero_id),
  FOREIGN KEY (tenant_id, numero_id) REFERENCES numero(tenant_id, id) ON DELETE CASCADE
);

CREATE TABLE agenda_aviso_do_dia (
  tenant_id  bigint      NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  numero_id  bigint      NOT NULL,
  dia        date        NOT NULL,
  tipo       text        NOT NULL CHECK (tipo IN ('sem_confirmacao', 'teto', 'resumo_da_manha')),
  enviado_em timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, numero_id, dia, tipo),
  FOREIGN KEY (tenant_id, numero_id) REFERENCES numero(tenant_id, id) ON DELETE CASCADE
);

ALTER TABLE agenda_envio_numero ENABLE ROW LEVEL SECURITY;
ALTER TABLE agenda_envio_numero FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON agenda_envio_numero USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());
ALTER TABLE agenda_aviso_do_dia ENABLE ROW LEVEL SECURITY;
ALTER TABLE agenda_aviso_do_dia FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON agenda_aviso_do_dia USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE agenda ADD COLUMN aviso_sem_confirmacao_hora text NOT NULL DEFAULT '08:30' CHECK (aviso_sem_confirmacao_hora ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$');

ALTER TABLE agenda_envio ADD COLUMN motivo text CHECK (motivo IS NULL OR char_length(motivo) <= 40);

SELECT set_config('app.camada', 'equipe', true);

-- A v2 por cima da vigente, mas só se a última versão ainda é a carga inicial da AG4: se o dono publicou uma versão própria antes, nada é publicado por cima dela (fica a pendência de o dono
-- incluir a regra da confirmação pedida na versão dele)
INSERT INTO equipe.ia_regras_da_agenda_versao (versao, texto, publicado_em, publicado_por, motivo)
  SELECT m.proxima, $ia$- Só ofereça horários devolvidos por agenda_horarios nesta conversa. Nunca invente nem calcule dia ou hora.
- Ofereça as opções e deixe a pessoa escolher. Se ela pedir dia e hora exatos, consulte; se estiverem livres, marque direto.
- Para marcar, você precisa do nome da pessoa. Se não souber, pergunte. O nome do WhatsApp não basta.
- Só diga que marcou, remarcou ou cancelou depois de a ferramenta devolver ok, e use o texto que ela devolveu.
- Se a ferramenta devolver erro com alternativas, ofereça as alternativas. Se devolver fora_do_prazo ou so_a_equipe, transfira com pre_agendamento.
- Sem horário que sirva, transfira como pré-agendamento.
- Serviço que você não pode marcar segue o pré-agendamento.
- Nunca pergunte nem comente assunto de saúde para escolher o serviço. Na dúvida sobre qual serviço, transfira.
- Em modo sugere, diga que o horário ficou reservado e que a equipe confirma em seguida.
- Marque um compromisso por vez. Você só vê e só mexe nos horários desta pessoa.
- Se um compromisso mostra "confirmação pedida em", a pessoa respondeu a essa confirmação: com sim, chame agenda_confirmar; se pedir outro horário, consulte e remarque; se não puder ir, cancele.
- Termine sempre com decidir.$ia$, now(), NULL, 'AG5: confirmação'
  FROM (SELECT coalesce(max(versao), 0) + 1 AS proxima FROM equipe.ia_regras_da_agenda_versao) m
  WHERE (SELECT motivo FROM equipe.ia_regras_da_agenda_versao ORDER BY versao DESC LIMIT 1) = 'Carga inicial: regras da agenda v1';

SELECT set_config('app.camada', '', true);
