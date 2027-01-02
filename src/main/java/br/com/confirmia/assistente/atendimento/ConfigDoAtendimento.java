package br.com.confirmia.assistente.atendimento;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;

/**
 * A configuração por número (estado.py:42-96): uma linha em {@code atendimento_config} para cada número, criada na subida
 * ({@link #garantirConfigs}), no gancho do número criado ou na primeira leitura. Toda leitura e escrita é por
 * {@code numero_id}.
 */
@Component
@NoPerfilAtendimento
public class ConfigDoAtendimento {

	/** Padrão de número novo (spec 43): não fala em atendente, transferência nem IA. */
	public static final String MENSAGEM_TRANSFERENCIA_PADRAO = "Vou verificar os detalhes com atenção e já te retorno.";
	/** Padrão de número novo (spec RS): mensagens da IA por hora, somando as conversas do número. */
	public static final int MAX_RESPOSTAS_HORA_PADRAO = 100;
	static final String COMANDOS = "comandos";
	static final long DIAS_DO_ACOMPANHADO = 7;

	private static final Set<String> COLUNAS = Set.of("modo", "agente_id", "limite_diario_usd", "agrupamento_s", "carencia_s",
			"retorno_ia_min", "horario_json", "fuso", "max_respostas_hora", "max_turnos_ia", "grupo_interno_jid",
			"alerta_sem_resposta_min", "mensagem_transferencia", "ia_instrucoes", "ia_base", "ia_modelo", "papel",
			"comandos_autorizados_json", "nicho", "nicho_versao", "nicho_aplicado_em");

	/** Todas as colunas de {@code atendimento_config}. */
	public record Config(long numeroId, String modo, Long agenteId, Double limiteDiarioUsd, int agrupamentoS, int carenciaS,
			int retornoIaMin, String horarioJson, String fuso, int maxRespostasHora, int maxTurnosIa, String grupoInternoJid,
			int alertaSemRespostaMin, String mensagemTransferencia, String atualizadoEm, String iaInstrucoes, String iaBase,
			String iaModelo, String papel, String comandosAutorizadosJson, @Nullable String nicho, @Nullable Integer nichoVersao,
			@Nullable String nichoAplicadoEm) {

		/** A mensagem de transferência que pode ir ao cliente: a que ainda tem marcador do modelo ({@code [A JU ESCREVE]}) dá lugar à frase padrão. */
		public String mensagemAoPassar() {
			return SecoesDaBase.preenchida(mensagemTransferencia) ? mensagemTransferencia : MENSAGEM_TRANSFERENCIA_PADRAO;
		}
	}

	private static final RowMapper<Config> MAPEADOR = (rs, i) -> new Config(rs.getLong("numero_id"), rs.getString("modo"),
			longOuNulo(rs, "agente_id"), doubleOuNulo(rs, "limite_diario_usd"), rs.getInt("agrupamento_s"),
			rs.getInt("carencia_s"), rs.getInt("retorno_ia_min"), rs.getString("horario_json"), rs.getString("fuso"),
			rs.getInt("max_respostas_hora"), rs.getInt("max_turnos_ia"), rs.getString("grupo_interno_jid"),
			rs.getInt("alerta_sem_resposta_min"), rs.getString("mensagem_transferencia"), rs.getString("atualizado_em"),
			rs.getString("ia_instrucoes"), rs.getString("ia_base"), rs.getString("ia_modelo"), rs.getString("papel"),
			rs.getString("comandos_autorizados_json"), rs.getString("nicho"), inteiroOuNulo(rs, "nicho_versao"), rs.getString("nicho_aplicado_em"));

	private static Long longOuNulo(ResultSet rs, String coluna) throws SQLException {
		long valor = rs.getLong(coluna);
		return rs.wasNull() ? null : valor;
	}

	private static @Nullable Integer inteiroOuNulo(ResultSet rs, String coluna) throws SQLException {
		int valor = rs.getInt(coluna);
		return rs.wasNull() ? null : valor;
	}

	private static Double doubleOuNulo(ResultSet rs, String coluna) throws SQLException {
		double valor = rs.getDouble(coluna);
		return rs.wasNull() ? null : valor;
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	ConfigDoAtendimento(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public void garantirConfig(long numeroId) {
		jdbc.sql("INSERT INTO atendimento_config (numero_id, atualizado_em, mensagem_transferencia, max_respostas_hora) VALUES (?, ?, ?, ?) "
				+ "ON CONFLICT(numero_id) DO NOTHING").params(numeroId, Tempo.agora(relogio), MENSAGEM_TRANSFERENCIA_PADRAO, MAX_RESPOSTAS_HORA_PADRAO)
				.update();
	}

	/** Uma linha de configuração (modo desligado) para cada número que ainda não tem. */
	public void garantirConfigs() {
		jdbc.sql("INSERT INTO atendimento_config (numero_id, atualizado_em, mensagem_transferencia, max_respostas_hora) "
				+ "SELECT id, ?, ?, ? FROM numero WHERE true ON CONFLICT(numero_id) DO NOTHING")
				.params(Tempo.agora(relogio), MENSAGEM_TRANSFERENCIA_PADRAO, MAX_RESPOSTAS_HORA_PADRAO).update();
	}

	/** Lida a cada mensagem e a cada pedido: só escreve se a linha ainda não existe. */
	public Config config(long numeroId) {
		Config linha = ler(numeroId);
		if (linha == null) {
			garantirConfig(numeroId);
			linha = ler(numeroId);
		}
		return linha;
	}

	private Config ler(long numeroId) {
		return jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numeroId).query(MAPEADOR).optional()
				.orElse(null);
	}

	/** As linhas de {@code atendimento_config} (as de um número, ou todas), por número, sem criar nenhuma (os indicadores, spec 15). */
	public Map<Long, Config> configs(@Nullable Long numeroId) {
		var saida = new java.util.LinkedHashMap<Long, Config>();
		var consulta = numeroId == null ? jdbc.sql("SELECT * FROM atendimento_config")
				: jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numeroId);
		for (Config c : consulta.query(MAPEADOR).list()) {
			saida.put(c.numeroId(), c);
		}
		return saida;
	}

	/** O término previsto do acompanhado (ISO local), nulo fora do modo acompanhado (spec X lote 3). */
	public @Nullable String acompanhadoAte(long numeroId) {
		return jdbc.sql("SELECT acompanhado_ate FROM atendimento_config WHERE numero_id = ?").param(numeroId).query(String.class)
				.optional().orElse(null);
	}

	/** O término do acompanhado na hora local do fuso do número (o que o cliente lê como "termina em dd/mm"); fuso inválido deixa a hora da instalação. */
	public @Nullable String acompanhadoAteNoFuso(long numeroId, @Nullable String fuso) {
		String ate = acompanhadoAte(numeroId);
		if (ate == null || fuso == null) {
			return ate;
		}
		try {
			return Tempo
					.formatar(java.time.LocalDateTime.parse(ate).atZone(relogio.getZone()).withZoneSameInstant(java.time.ZoneId.of(fuso)).toLocalDateTime());
		}
		catch (java.time.DateTimeException invalido) {
			return ate;
		}
	}

	/** O número com papel 'comandos' (spec 27): no máximo um, pelo índice único da migração 0011. */
	public Long numeroDeComandosId() {
		return jdbc.sql("SELECT numero_id FROM atendimento_config WHERE papel = ?").param(COMANDOS).query(Long.class).optional()
				.orElse(null);
	}

	/** A lista de telefones autorizados da config, nunca o JSON cru (gravado só pela rota, já normalizado). */
	public List<String> comandosAutorizados(Config config) {
		Object lista;
		try {
			String json = config.comandosAutorizadosJson();
			lista = JsonDoPythonLido.ler(json == null || json.isEmpty() ? "[]" : json);
		}
		catch (RuntimeException invalido) {
			return List.of();
		}
		var saida = new ArrayList<String>();
		if (lista instanceof List<?> itens) {
			for (Object item : itens) {
				if (item instanceof String texto) {
					saida.add(texto);
				}
			}
		}
		return saida;
	}

	public boolean temConversaAguardando(long numeroId) {
		return jdbc.sql("SELECT 1 FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id WHERE c.numero_id = ? "
				+ "AND a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL LIMIT 1").param(numeroId)
				.query(Integer.class).optional().isPresent();
	}

	/** Os nomes das colunas vêm do código (a rota da spec 14), nunca do usuário: aqui só os conhecidos passam. */
	public Config atualizarConfig(long numeroId, Map<String, Object> campos) {
		garantirConfig(numeroId);
		if (campos != null && !campos.isEmpty()) {
			var atribuicoes = new ArrayList<String>();
			for (String nome : campos.keySet()) {
				if (!COLUNAS.contains(nome)) {
					throw new IllegalArgumentException("coluna desconhecida em atendimento_config: " + nome);
				}
				atribuicoes.add(nome + " = ?");
			}
			var valores = new ArrayList<Object>(campos.values());
			// O acompanhado (sombra) dura uma semana a contar de quando o número entra nele; o modo nunca muda sozinho na data (DXL3.2)
			if (campos.containsKey("modo")) {
				// Decidido no próprio UPDATE (o SET lê a linha antiga): dois PUTs ao mesmo tempo nunca deixam sombra sem data
				if ("sombra".equals(campos.get("modo"))) {
					atribuicoes.add("acompanhado_ate = CASE WHEN modo = 'sombra' THEN acompanhado_ate ELSE CAST(? AS timestamptz) END");
					valores.add(Tempo.mais(Tempo.agora(relogio), Duration.ofDays(DIAS_DO_ACOMPANHADO)));
				}
				else {
					atribuicoes.add("acompanhado_ate = NULL");
				}
			}
			var comando = jdbc.sql("UPDATE atendimento_config SET " + String.join(", ", atribuicoes)
					+ ", atualizado_em = ? WHERE numero_id = ?");
			for (Object valor : valores) {
				comando = comando.param(valor);
			}
			comando.param(Tempo.agora(relogio)).param(numeroId).update();
		}
		return config(numeroId);
	}
}
