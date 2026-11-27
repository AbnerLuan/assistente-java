package br.com.confirmia.assistente.atendimento.painel;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor;
import br.com.confirmia.assistente.atendimento.HorarioComercial;
import br.com.confirmia.assistente.atendimento.Modos;
import br.com.confirmia.assistente.base.banco.SqlPortavel;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O resumo dos números (spec 38) e os custos de um número (rotas.py:521-586): só banco, nenhum pedido à Evolution, e nenhuma
 * resposta leva o jid do grupo. Cada contagem e cada soma é do número da linha (garantia 3).
 */
@Component
@NoPerfilAtendimento
public class ResumoDosNumeros {

	private static final int DIAS_DE_CUSTO = 30;

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final EscolhaDoProvedor provedor;
	private final HorarioComercial horario;
	private final Modos modos;

	ResumoDosNumeros(JdbcClient jdbc, Clock relogio, EscolhaDoProvedor provedor, HorarioComercial horario, Modos modos) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.provedor = provedor;
		this.horario = horario;
		this.modos = modos;
	}

	/** O {@code bool()} do Python sobre um valor lido do JSON. */
	private static boolean verdadeiro(Object valor) {
		if (valor == null) {
			return false;
		}
		if (valor instanceof Boolean b) {
			return b;
		}
		if (valor instanceof java.math.BigInteger i) {
			return i.signum() != 0;
		}
		if (valor instanceof java.math.BigDecimal d) {
			return d.signum() != 0;
		}
		if (valor instanceof Number n) {
			return n.doubleValue() != 0.0;
		}
		if (valor instanceof String s) {
			return !s.isEmpty();
		}
		if (valor instanceof Collection<?> c) {
			return !c.isEmpty();
		}
		if (valor instanceof Map<?, ?> m) {
			return !m.isEmpty();
		}
		return true;
	}

	/** Nenhum dia tem faixa, ou o JSON gravado está corrompido ou não é objeto: {@code sem_horario}. */
	public static boolean semHorario(String horarioJson) {
		Object faixas;
		try {
			faixas = JsonDoPythonLido.ler(horarioJson == null ? "" : horarioJson);
		}
		catch (RuntimeException corrompido) {
			return true;
		}
		if (!(faixas instanceof Map<?, ?> dias)) {
			return true;
		}
		for (String dia : HorarioComercial.DIAS) {
			if (verdadeiro(dias.get(dia))) {
				return false;
			}
		}
		return true;
	}

	private Map<Long, Long> contagem(String sql) {
		var saida = new HashMap<Long, Long>();
		jdbc.sql(sql).query((rs, i) -> {
			saida.put(rs.getLong("numero_id"), rs.getLong("n"));
			return null;
		}).list();
		return saida;
	}

	public List<Map<String, Object>> resumo() {
		var aguardando = contagem("SELECT c.numero_id, count(*) AS n FROM atendimento_conversa a JOIN conversa c "
				+ "ON c.id = a.conversa_id WHERE a.estado = 'humano' AND a.aguardando_humano_desde IS NOT NULL "
				+ "GROUP BY c.numero_id");
		var sugestoes = contagem("SELECT c.numero_id, count(*) AS n FROM atendimento_pedido p JOIN conversa c "
				+ "ON c.id = p.conversa_id WHERE p.modo = 'sombra' AND p.concluido_em IS NOT NULL AND p.avaliacao IS NULL "
				+ "GROUP BY c.numero_id");
		boolean provedorOk = provedor.configurado();
		record Linha(long numeroId, boolean ativo, String modo, String papel, String horarioJson, String fuso, String grupo) {
		}
		// Número sem linha em atendimento_config é desligado/atendimento, sem escrever nada (como em /modos)
		var linhas = jdbc.sql("SELECT n.id AS numero_id, n.ativo, coalesce(c.modo, 'desligado') AS modo, "
				+ "coalesce(c.papel, 'atendimento') AS papel, coalesce(c.horario_json, '{}') AS horario_json, "
				+ "coalesce(c.fuso, 'America/Sao_Paulo') AS fuso, c.grupo_interno_jid FROM numero n "
				+ "LEFT JOIN atendimento_config c ON c.numero_id = n.id ORDER BY n.id")
				.query((rs, i) -> new Linha(rs.getLong("numero_id"), rs.getBoolean("ativo"), rs.getString("modo"),
						rs.getString("papel"), rs.getString("horario_json"), rs.getString("fuso"), rs.getString("grupo_interno_jid")))
				.list();
		var saida = new ArrayList<Map<String, Object>>();
		for (Linha l : linhas) {
			boolean sem = semHorario(l.horarioJson());
			var cfg = new ConfigDoAtendimento.Config(l.numeroId(), l.modo(), null, null, 0, 0, 0, l.horarioJson(), l.fuso(), 0, 0,
					l.grupo(), 0, null, null, null, null, null, l.papel(), null, null, null, null);
			boolean dentro = !sem && horario.dentroAgora(cfg);
			String motivo = modos.motivoDaResposta(cfg, l.ativo(), provedorOk, dentro, sem);
			var item = new LinkedHashMap<String, Object>();
			item.put("numero_id", l.numeroId());
			item.put("modo", l.modo());
			item.put("papel", l.papel());
			item.put("horario", sem ? "sem_horario" : dentro ? "dentro" : "fora");
			item.put("grupo_configurado", l.grupo() != null && !l.grupo().isEmpty());
			item.put("aguardando", aguardando.getOrDefault(l.numeroId(), 0L));
			item.put("sugestoes_sem_avaliacao", sugestoes.getOrDefault(l.numeroId(), 0L));
			item.put("ia_responde", Modos.MOTIVOS_QUE_RESPONDEM.contains(motivo));
			item.put("motivo", motivo);
			saida.add(item);
		}
		return saida;
	}

	/** Gasto da IA na nuvem com as conversas deste número, hoje e nos últimos 30 dias (hoje incluso). */
	public Map<String, Object> custos(long numeroId) {
		// O dia de db.agora(), o mesmo relógio que grava o uso
		LocalDate hoje = LocalDate.parse(RelogioDoPainel.agora(relogio).substring(0, 10));
		String desde = hoje.minusDays(DIAS_DE_CUSTO - 1).toString();
		double[] soma = jdbc.sql("SELECT " + SqlPortavel.somaReal("CASE WHEN u.criado_em >= :hoje THEN u.custo_usd END") + " AS hoje, "
				+ SqlPortavel.somaReal("u.custo_usd") + " AS periodo FROM uso u JOIN conversa c ON c.id = u.conversa_id "
				+ "WHERE c.numero_id = :numero AND u.criado_em >= :desde")
				.param("hoje", hoje.toString()).param("numero", numeroId).param("desde", desde)
				.query((rs, i) -> new double[]{rs.getDouble("hoje"), rs.getDouble("periodo")}).single();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("provedor", provedor.nuvemAtiva() ? EscolhaDoProvedor.NUVEM : EscolhaDoProvedor.EMPRESA);
		saida.put("hoje", soma[0]);
		saida.put("ultimos_30_dias", soma[1]);
		saida.put("desde", desde);
		return saida;
	}

	/** O modo e o papel de todos os números (spec 32). Número sem linha é desligado/atendimento, sem escrever nada. */
	List<Map<String, Object>> modos() {
		return jdbc.sql("SELECT n.id AS numero_id, coalesce(c.modo, 'desligado') AS modo, "
				+ "coalesce(c.papel, 'atendimento') AS papel FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id "
				+ "ORDER BY n.id")
				.query((rs, i) -> {
					var m = new LinkedHashMap<String, Object>();
					m.put("numero_id", rs.getLong("numero_id"));
					m.put("modo", rs.getString("modo"));
					m.put("papel", rs.getString("papel"));
					return (Map<String, Object>) m;
				}).list();
	}
}
