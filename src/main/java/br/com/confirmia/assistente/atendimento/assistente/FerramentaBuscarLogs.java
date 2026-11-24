package br.com.confirmia.assistente.atendimento.assistente;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.ArgumentoInvalido;
import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.Periodo;

/** {@code buscar_logs}: registros do log do servidor nos últimos 7 dias, do mais recente para o mais antigo. */
final class FerramentaBuscarLogs implements FerramentaDaAssistente {

	private static final List<String> NIVEIS_DE_LOG = List.of("INFO", "WARNING", "ERROR");
	private static final List<String> NIVEIS = List.of("INFO", "WARNING", "ERROR", "CRITICAL");

	private final Map<String, Object> propriedades = new LinkedHashMap<>(FerramentaDaAssistente.propriedadesDoPeriodo());

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final MascaraDaAssistente mascara;

	FerramentaBuscarLogs(JdbcClient jdbc, Clock relogio, MascaraDaAssistente mascara) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.mascara = mascara;
		var nivelComEnum = new LinkedHashMap<String, Object>();
		nivelComEnum.put("type", "string");
		nivelComEnum.put("enum", NIVEIS_DE_LOG);
		nivelComEnum.put("description", "Nível mínimo. Padrão: INFO.");
		propriedades.put("nivel", nivelComEnum);
		propriedades.put("origem", FerramentaDaAssistente.propriedade("string", "Prefixo do nome do logger."));
		propriedades.put("busca", FerramentaDaAssistente.propriedade("string", "Texto na mensagem ou no traceback."));
		propriedades.put("limite", FerramentaDaAssistente.inteiroComLimites(FerramentasDaAssistente.LIMITE_LOGS, "Padrão 50."));
	}

	@Override
	public String nome() {
		return "buscar_logs";
	}

	@Override
	public String descricao() {
		return "Registros do log do servidor (últimos 7 dias), do mais recente para o mais antigo.";
	}

	@Override
	public Map<String, Object> propriedades() {
		return propriedades;
	}

	@Override
	public List<String> obrigatorios() {
		return List.of();
	}

	@Override
	public Object executar(Map<String, Object> args) {
		Periodo p = ArgumentosDaFerramenta.periodo(args, relogio);
		String nivel = ArgumentosDaFerramenta.texto(args, "nivel", 10);
		if (nivel == null) {
			nivel = "INFO";
		}
		if (!NIVEIS_DE_LOG.contains(nivel)) {
			throw new ArgumentoInvalido("nivel precisa ser um de " + String.join(", ", NIVEIS_DE_LOG));
		}
		String origem = ArgumentosDaFerramenta.texto(args, "origem", 200);
		String busca = ArgumentosDaFerramenta.texto(args, "busca", 200);
		Long limite = ArgumentosDaFerramenta.inteiro(args, "limite", 1, FerramentasDaAssistente.LIMITE_LOGS, 50L);
		// limite nulo (a chave presente com null): no SQLite o LIMIT NULL dava erro de tipo e a ferramenta devolvia o erro genérico; no PostgreSQL seria
		// sem limite. O erro genérico fica, para a ferramenta nunca devolver o banco inteiro.
		if (limite == null) {
			throw new IllegalStateException("limite nulo");
		}
		List<String> niveis = NIVEIS.subList(NIVEIS.indexOf(nivel), NIVEIS.size());
		var filtros = new ArrayList<String>(
				List.of("criado_em >= ?", "criado_em <= ?", "nivel IN (" + String.join(",", Collections.nCopies(niveis.size(), "?")) + ")"));
		var params = new ArrayList<Object>(List.of(p.desde(), p.ate()));
		params.addAll(niveis);
		if (origem != null) {
			filtros.add("origem ILIKE ? ESCAPE '\\'");
			params.add(escaparLike(origem) + "%");
		}
		if (busca != null) {
			filtros.add("(mensagem ILIKE ? ESCAPE '\\' OR traceback ILIKE ? ESCAPE '\\')");
			params.add("%" + escaparLike(busca) + "%");
			params.add("%" + escaparLike(busca) + "%");
		}
		params.add(limite);
		var linhas = jdbc.sql("SELECT id, criado_em, nivel, origem, mensagem, traceback FROM log_servidor WHERE " + String.join(" AND ", filtros)
				+ " ORDER BY id DESC LIMIT ?").params(params).query().listOfRows();
		var registros = new ArrayList<Map<String, Object>>();
		for (var linha : linhas) {
			var r = new LinkedHashMap<String, Object>();
			r.put("id", linha.get("id"));
			r.put("em", linha.get("criado_em"));
			r.put("nivel", linha.get("nivel"));
			r.put("origem", linha.get("origem"));
			r.put("mensagem", mascara.cortarSeTexto(linha.get("mensagem"), FerramentasDaAssistente.CORTE_LOG));
			r.put("traceback", mascara.cortarSeTexto(linha.get("traceback"), FerramentasDaAssistente.CORTE_TRACEBACK));
			registros.add(r);
		}
		var saida = new LinkedHashMap<String, Object>();
		var periodo = new LinkedHashMap<String, Object>();
		periodo.put("desde", p.desde());
		periodo.put("ate", p.ate());
		saida.put("periodo", periodo);
		saida.put("nivel_minimo", nivel);
		saida.put("total", linhas.size());
		saida.put("registros", registros);
		return saida;
	}

	private static String escaparLike(String texto) {
		return texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}
}
