package br.com.confirmia.assistente.atendimento.agenda;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.IndicadoresDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O uso da IA na agenda (AG8, DG8.7), lido de {@code atendimento_pedido.agenda_json} (voltas, custo, efeitos), dos envios ativos da agenda e dos comandos do grupo (AG7). Os
 * pedidos "com ferramentas da agenda" são os que gravaram o {@code agenda_json} (o laço com a agenda valendo). O custo por marcação é o custo dos pedidos que marcaram (efeito {@code marcar}
 * não simulado) sobre as marcações que fizeram. Nada de texto do contato.
 */
@Component
@NoPerfilAtendimento
class UsoDaIaNaAgenda {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int CASAS = 6;

	private final JdbcClient jdbc;
	private final ConsultasDaAgenda consultas;
	private final IndicadoresDaAgenda indicadores;

	UsoDaIaNaAgenda(JdbcClient jdbc, ConsultasDaAgenda consultas, IndicadoresDaAgenda indicadores) {
		this.jdbc = jdbc;
		this.consultas = consultas;
		this.indicadores = indicadores;
	}

	/** O uso no período (datas do fuso da agenda, inclusivas). */
	UsoDaIaNaAgendaOut calcular(LocalDate desde, LocalDate ate) {
		ZoneId fuso = ZoneId.of(consultas.agenda().fuso());
		Instant inicio = desde.atStartOfDay(fuso).toInstant();
		Instant fim = ate.plusDays(1).atStartOfDay(fuso).toInstant();
		var linhas = jdbc.sql("SELECT agenda_json, erro FROM atendimento_pedido WHERE agenda_json IS NOT NULL AND iniciado_em >= ? AND iniciado_em < ?")
				.params(OffsetDateTime.ofInstant(inicio, ZoneOffset.UTC), OffsetDateTime.ofInstant(fim, ZoneOffset.UTC))
				.query((rs, i) -> new String[]{rs.getString("agenda_json"), rs.getString("erro")}).list();
		var voltas = new ArrayList<Integer>();
		long foraDoContrato = 0;
		long marcacoes = 0;
		BigDecimal custoDasMarcacoes = BigDecimal.ZERO;
		for (String[] linha : linhas) {
			JsonNode json = lerJson(linha[0]);
			if (json == null) {
				continue;
			}
			voltas.add(json.path("voltas").asInt(0));
			if ("fora_do_contrato".equals(linha[1])) {
				foraDoContrato++;
			}
			long marcou = 0;
			for (JsonNode efeito : json.path("efeitos")) {
				if ("marcar".equals(efeito.path("acao").asString("")) && !efeito.path("simulado").asBoolean(false)) {
					marcou++;
				}
			}
			if (marcou > 0) {
				marcacoes += marcou;
				custoDasMarcacoes = custoDasMarcacoes.add(BigDecimal.valueOf(json.path("custo_usd").asDouble(0)));
			}
		}
		BigDecimal porMarcacao = marcacoes == 0 ? null : custoDasMarcacoes.divide(BigDecimal.valueOf(marcacoes), CASAS, RoundingMode.HALF_UP);
		var envios = indicadores.enviosAtivos(desde, ate).stream().map(e -> new UsoDaIaNaAgendaOut.Envio(e.tipo(), e.estado(), e.quantos())).toList();
		return new UsoDaIaNaAgendaOut(new UsoDaIaNaAgendaOut.Periodo(desde.toString(), ate.toString(), (int) ChronoUnit.DAYS.between(desde, ate) + 1),
				voltas.size(),
				new UsoDaIaNaAgendaOut.Voltas(media(voltas), p90(voltas)), foraDoContrato, marcacoes, custoDasMarcacoes.setScale(CASAS, RoundingMode.HALF_UP),
				porMarcacao,
				comandosDoGrupo(inicio, fim), envios);
	}

	/** Os comandos do grupo no período (AG7, {@code agenda_comando}: um por mensagem, com o custo da IA); sem nenhum, {@code null} (o campo some da resposta). */
	private UsoDaIaNaAgendaOut.@Nullable Comandos comandosDoGrupo(Instant inicio, Instant fim) {
		var linha = jdbc.sql("SELECT count(*) AS total, coalesce(sum(custo_usd), 0) AS custo FROM agenda_comando WHERE criado_em >= ? AND criado_em < ?")
				.params(OffsetDateTime.ofInstant(inicio, ZoneOffset.UTC), OffsetDateTime.ofInstant(fim, ZoneOffset.UTC))
				.query((rs, i) -> new Object[]{rs.getLong("total"), rs.getBigDecimal("custo")}).single();
		long total = (Long) linha[0];
		if (total == 0) {
			return null;
		}
		BigDecimal custo = ((BigDecimal) linha[1]).setScale(CASAS, RoundingMode.HALF_UP);
		return new UsoDaIaNaAgendaOut.Comandos(total, custo, custo.divide(BigDecimal.valueOf(total), CASAS, RoundingMode.HALF_UP));
	}

	private static @Nullable JsonNode lerJson(String texto) {
		try {
			return JSON.readTree(texto);
		}
		catch (RuntimeException invalido) {
			return null;
		}
	}

	private static @Nullable Double media(java.util.List<Integer> voltas) {
		return voltas.isEmpty() ? null
				: BigDecimal.valueOf(voltas.stream().mapToInt(Integer::intValue).average().orElse(0)).setScale(1, RoundingMode.HALF_UP).doubleValue();
	}

	/** O p90 pelo posto mais próximo: o menor valor com pelo menos 90% dos pedidos até ele. */
	private static @Nullable Integer p90(java.util.List<Integer> voltas) {
		if (voltas.isEmpty()) {
			return null;
		}
		var ordenadas = new ArrayList<>(voltas);
		Collections.sort(ordenadas);
		int posto = (int) Math.ceil(0.9 * ordenadas.size());
		return ordenadas.get(Math.max(posto, 1) - 1);
	}
}
