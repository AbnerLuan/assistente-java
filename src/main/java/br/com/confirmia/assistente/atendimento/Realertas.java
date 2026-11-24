package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os realertas (transferencia.py:250-342, spec 07): conversas aguardando um atendente há mais de alerta_sem_resposta_min ×
 * (alertas_enviados + 1), com menos de {@link #MAX_REALERTAS} realertas e grupo configurado, e com pelo menos
 * alerta_sem_resposta_min desde o último aviso (nunca dois colados). A contagem sobe <b>antes</b> do envio, só se não mudou desde a
 * leitura, junto com o evento que marca a cadência: reinício ou cancelamento no meio perdem no máximo um aviso, nunca o duplicam.
 * O laço (a cada 60 s) é do {@link TarefasDoAtendimento}.
 */
@Component
@NoPerfilAtendimento
public class Realertas {

	private static final Logger log = LoggerFactory.getLogger(Realertas.class);
	/** Realertas por transferência, além do aviso: no máximo 3 avisos no total. */
	static final int MAX_REALERTAS = 2;
	static final int INTERVALO_S = 60;
	/**
	 * Eventos (atendimento_evento, sem migração) que marcam a cadência dos realertas: cada realerta e a retomada depois de uma
	 * queda longa. O próximo realerta só sai alerta_sem_resposta_min depois do mais recente deles (ou da transferência).
	 */
	public static final String EVENTO_REALERTA = "aviso_equipe";
	static final String EVENTO_RETOMADA = "avisos_retomados";

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final EstadoDaConversa estado;
	private final Transferencias transferencias;

	Realertas(JdbcClient jdbc, Clock relogio, EstadoDaConversa estado, Transferencias transferencias) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.estado = estado;
		this.transferencias = transferencias;
	}

	/**
	 * Momento do último aviso desta transferência: a transferência (o aviso sai logo depois), o último realerta ou a retomada depois
	 * de uma queda, o mais recente.
	 */
	private String ultimaMarca(long conversaId, String desde) {
		String em = jdbc.sql("SELECT max(criado_em) FROM atendimento_evento WHERE conversa_id = ? AND tipo IN (?, ?) AND criado_em >= ?")
				.params(conversaId, EVENTO_REALERTA, EVENTO_RETOMADA, desde).query(String.class).optional().orElse(null);
		return em == null || em.isEmpty() ? desde : em.compareTo(desde) > 0 ? em : desde;
	}

	/**
	 * Na subida depois de uma queda longa (batimento do agendador, spec 06): o webhook pode ter perdido a resposta do atendente, e os
	 * realertas atrasados sairiam todos de uma vez. A cadência recomeça agora: o próximo realerta de cada conversa aguardando só
	 * sai alerta_sem_resposta_min depois da subida (e com a espera real no texto). Devolve quantas conversas.
	 */
	public int retomarDepoisDaQueda(String momento, String vivoEm) {
		List<Long> conversas = estado.emTransacao(() -> {
			List<Long> aguardando = jdbc.sql("SELECT conversa_id FROM atendimento_conversa WHERE estado = 'humano' "
					+ "AND aguardando_humano_desde IS NOT NULL AND alertas_enviados < ?").param(MAX_REALERTAS).query(Long.class)
					.list();
			var dados = new LinkedHashMap<String, Object>();
			dados.put("fora_desde", vivoEm);
			String json = JsonDoPythonLido.dumps(dados, true);
			for (long conversaId : aguardando) {
				jdbc.sql("INSERT INTO atendimento_evento (conversa_id, tipo, origem, dados_json, criado_em) "
						+ "VALUES (?, ?, 'sistema', ?, ?)").params(conversaId, EVENTO_RETOMADA, json, momento).update();
			}
			return aguardando;
		});
		if (!conversas.isEmpty()) {
			log.info("Atendimento: realertas de {} conversa(s) aguardando recomeçam a contar da subida", conversas.size());
		}
		return conversas.size();
	}

	private record Aguardando(long conversaId, String desde, int alertas, int prazoMin) {
	}

	/** Uma passada. Devolve quantos realertas saíram. */
	public int realertar() {
		List<Aguardando> linhas = jdbc.sql("SELECT a.conversa_id, a.aguardando_humano_desde, a.alertas_enviados, "
				+ "cfg.alerta_sem_resposta_min FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id "
				+ "JOIN atendimento_config cfg ON cfg.numero_id = c.numero_id "
				+ "WHERE a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL AND a.alertas_enviados < ? "
				+ "AND cfg.grupo_interno_jid IS NOT NULL ORDER BY a.aguardando_humano_desde, a.conversa_id")
				.param(MAX_REALERTAS)
				.query((rs, i) -> new Aguardando(rs.getLong("conversa_id"), rs.getString("aguardando_humano_desde"),
						rs.getInt("alertas_enviados"), rs.getInt("alerta_sem_resposta_min")))
				.list();
		int enviados = 0;
		for (Aguardando linha : linhas) {
			String agora = Tempo.agora(relogio);
			double espera = Tempo.minutos(linha.desde(), agora);
			if (espera < (double) linha.prazoMin() * (linha.alertas() + 1)) {
				continue;
			}
			if (Tempo.minutos(ultimaMarca(linha.conversaId(), linha.desde()), agora) < linha.prazoMin()) {
				continue;
			}
			int minutos = (int) espera;
			boolean marcou = estado.emTransacao(() -> {
				int mudou = jdbc.sql("UPDATE atendimento_conversa SET alertas_enviados = alertas_enviados + 1, atualizado_em = ? "
						+ "WHERE conversa_id = ? AND estado = 'humano' AND alertas_enviados = ? AND aguardando_humano_desde = ?")
						.params(agora, linha.conversaId(), linha.alertas(), linha.desde()).update();
				if (mudou == 0) {
					return false;
				}
				Map<String, Object> dados = new LinkedHashMap<>();
				dados.put("realerta", linha.alertas() + 1);
				dados.put("espera_min", minutos);
				jdbc.sql("INSERT INTO atendimento_evento (conversa_id, tipo, origem, dados_json, criado_em) "
						+ "VALUES (?, ?, 'sistema', ?, ?)")
						.params(linha.conversaId(), EVENTO_REALERTA, JsonDoPythonLido.dumps(dados, true), agora).update();
				return true;
			});
			if (!marcou) {
				continue;
			}
			if (transferencias.avisar(linha.conversaId(), minutos, linha.desde())) {
				enviados++;
			}
		}
		return enviados;
	}
}
