package br.com.confirmia.assistente.agenda.infra;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@link AvisosDaAgenda} sobre {@code agenda.avisos_json}, {@code agenda.resumo_hora} e {@code agenda_aviso_telefone} (V50), da agenda do cliente (a criada pelo padrão, ou a de menor id). */
@Component
@NoPerfilAtendimento
class AvisosDaAgendaNoBanco implements AvisosDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(AvisosDaAgendaNoBanco.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Pattern HORA = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");
	private static final String AGENDA_DO_CLIENTE = "(SELECT id FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1)";

	private final JdbcClient jdbc;
	private final PortaoDaAgenda portao;
	private final TransactionTemplate transacao;
	private final Clock relogio;

	AvisosDaAgendaNoBanco(JdbcClient jdbc, PortaoDaAgenda portao, TransactionTemplate transacao, Clock relogio) {
		this.jdbc = jdbc;
		this.portao = portao;
		this.transacao = transacao;
		this.relogio = relogio;
	}

	private static Map<String, Boolean> padrao() {
		var m = new LinkedHashMap<String, Boolean>();
		TIPOS.forEach(t -> m.put(t, true));
		return m;
	}

	private static Map<String, Boolean> lerAvisos(@Nullable String json) {
		var avisos = padrao();
		if (json == null) {
			return avisos;
		}
		try {
			JsonNode no = JSON.readTree(json);
			for (String tipo : TIPOS) {
				if (no.path(tipo).isBoolean()) {
					avisos.put(tipo, no.path(tipo).asBoolean());
				}
			}
		}
		catch (RuntimeException ilegivel) {
			log.warn("Agenda: avisos_json ilegível, valem os padrões");
		}
		return avisos;
	}

	@Override
	public Visao ver() {
		portao.exigir();
		var linha = jdbc.sql("SELECT avisos_json::text AS avisos, resumo_hora FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1")
				.query((rs, i) -> new String[]{rs.getString("avisos"), rs.getString("resumo_hora")}).optional()
				.orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
		return new Visao(lerAvisos(linha[0]), linha[1], telefones(), grupoSemPrefixo());
	}

	@Override
	public boolean ligado(String tipo) {
		try {
			String json = jdbc.sql("SELECT avisos_json::text FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1").query(String.class).optional()
					.orElse(null);
			return lerAvisos(json).getOrDefault(tipo, true);
		}
		catch (RuntimeException falha) {
			log.warn("Agenda: não foi possível ler os avisos ({}); valem os padrões", falha.getClass().getSimpleName());
			return true;
		}
	}

	@Override
	public String resumoHora() {
		return jdbc.sql("SELECT resumo_hora FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1").query(String.class).optional()
				.orElse(RESUMO_HORA_PADRAO);
	}

	@Override
	public void salvar(@Nullable Map<String, Boolean> avisos, @Nullable String resumoHora) {
		portao.exigir();
		var erros = new LinkedHashMap<String, String>();
		if (avisos != null) {
			for (String tipo : avisos.keySet()) {
				if (!TIPOS.contains(tipo)) {
					erros.put("avisos", "aviso desconhecido: " + tipo);
				}
			}
		}
		if (resumoHora != null && !HORA.matcher(resumoHora).matches()) {
			erros.put("resumo_hora", "informe a hora no formato HH:MM, por exemplo 07:30");
		}
		if (!erros.isEmpty()) {
			throw new ErrosDeValidacao(erros);
		}
		transacao.executeWithoutResult(status -> {
			var linha = jdbc.sql("SELECT id, avisos_json::text AS avisos FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1 FOR UPDATE")
					.query((rs, i) -> new Object[]{rs.getLong("id"), rs.getString("avisos")}).optional().orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			long id = (Long) linha[0];
			if (avisos != null) {
				var novos = lerAvisos((String) linha[1]);
				novos.putAll(avisos);
				jdbc.sql("UPDATE agenda SET avisos_json = CAST(? AS jsonb), atualizado_em = ? WHERE id = ?").params(JSON.writeValueAsString(novos), agora(), id)
						.update();
			}
			if (resumoHora != null) {
				jdbc.sql("UPDATE agenda SET resumo_hora = ?, atualizado_em = ? WHERE id = ?").params(resumoHora, agora(), id).update();
			}
		});
	}

	private OffsetDateTime agora() {
		return OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC);
	}

	@Override
	public List<Telefone> telefones() {
		return jdbc.sql("SELECT id, telefone, opera FROM agenda_aviso_telefone WHERE agenda_id = " + AGENDA_DO_CLIENTE + " ORDER BY id")
				.query((rs, i) -> new Telefone(rs.getLong("id"), rs.getString("telefone"), rs.getBoolean("opera"))).list();
	}

	@Override
	public boolean grupoSemPrefixo() {
		return jdbc.sql("SELECT grupo_sem_prefixo FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1").query(Boolean.class).optional().orElse(false);
	}

	@Override
	public void definirGrupoSemPrefixo(boolean semPrefixo) {
		portao.exigir();
		jdbc.sql("UPDATE agenda SET grupo_sem_prefixo = ?, atualizado_em = ? WHERE id = " + AGENDA_DO_CLIENTE).params(semPrefixo, agora()).update();
	}

	@Override
	public boolean definirOpera(long id, boolean opera) {
		portao.exigir();
		return jdbc.sql("UPDATE agenda_aviso_telefone SET opera = ? WHERE id = ? AND agenda_id = " + AGENDA_DO_CLIENTE).params(opera, id).update() > 0;
	}

	@Override
	public Telefone adicionarTelefone(String telefone, @Nullable Long usuarioId) {
		portao.exigir();
		if (!telefone.matches("[0-9]{8,20}")) {
			throw new ErrosDeValidacao(java.util.Map.of("telefone", "informe só os dígitos do telefone, com DDD"));
		}
		return java.util.Objects.requireNonNull(transacao.execute(status -> {
			Long agendaId = jdbc.sql("SELECT id FROM agenda ORDER BY criada_pelo_padrao DESC, id LIMIT 1 FOR UPDATE").query(Long.class).optional()
					.orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			long total = jdbc.sql("SELECT count(*) FROM agenda_aviso_telefone WHERE agenda_id = ?").param(agendaId).query(Long.class).single();
			if (total >= MAXIMO_DE_TELEFONES) {
				throw new ErroDaAgenda("limite_de_telefones");
			}
			try {
				long id = jdbc.sql("INSERT INTO agenda_aviso_telefone (agenda_id, telefone, criado_em, criado_por) VALUES (?, ?, ?, ?) RETURNING id")
						.params(java.util.Arrays.asList(agendaId, telefone, agora(), usuarioId)).query(Long.class).single();
				return new Telefone(id, telefone, false);
			}
			catch (DuplicateKeyException repetido) {
				throw new ErroDaAgenda("telefone_repetido");
			}
		}));
	}

	@Override
	public Optional<Telefone> removerTelefone(long id) {
		portao.exigir();
		return jdbc.sql("DELETE FROM agenda_aviso_telefone WHERE id = ? AND agenda_id = " + AGENDA_DO_CLIENTE + " RETURNING id, telefone, opera")
				.param(id).query((rs, i) -> new Telefone(rs.getLong("id"), rs.getString("telefone"), rs.getBoolean("opera"))).optional();
	}
}
