package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroInternoDoPython;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os grupos de transferência (evento {@code estado_alterado} para {@code humano}) e a contagem por grupo (indicadores.py:39-50,
 * :256-264 e :599-613), a base do resumo do modo sombra e dos indicadores. Toda leitura junta {@code conversa} e filtra por
 * {@code numero_id} quando há filtro (garantia 3).
 */
@Component
@NoPerfilAtendimento
public class ContagemDeTransferencias {

	static final String POR_EMPRESA = "ia";
	public static final String PELO_ATENDENTE = "atendente";
	public static final String PELO_PAINEL = "painel";

	/** Na ordem do painel: a pedida pela empresa, as automáticas, o colaborador e o painel. */
	public static final Map<String, String> ROTULOS = rotulos();

	/**
	 * Os motivos de passagem: só o que a IA ou o sistema passou (spec X lote 3, DXL3.5). Quando a equipe escreve ou assume pelo painel não é passagem
	 * ({@link #assumidaPelaEquipe}), e esses dois grupos ficam fora daqui.
	 */
	public static final Map<String, String> ROTULOS_DE_PASSAGEM = rotulosDePassagem();

	/** As que deixam o cliente aguardando um atendente: entram na espera depois da transferência. */
	public static final List<String> ESPERAM_ATENDENTE = List.of("ia", "sistema");

	private static Map<String, String> rotulos() {
		var m = new LinkedHashMap<String, String>();
		m.put(POR_EMPRESA, "pedida pela empresa");
		m.putAll(Transferencias.AUTOMATICAS);
		m.put(PELO_ATENDENTE, "o colaborador assumiu escrevendo");
		m.put(PELO_PAINEL, "passada pelo painel");
		return Collections.unmodifiableMap(m);
	}

	private static Map<String, String> rotulosDePassagem() {
		var m = new LinkedHashMap<>(ROTULOS);
		m.remove(PELO_ATENDENTE);
		m.remove(PELO_PAINEL);
		return Collections.unmodifiableMap(m);
	}

	/** A equipe escreveu ou assumiu pelo painel: a conversa foi para o humano, mas ninguém "passou" (DXL3.5). */
	public static boolean assumidaPelaEquipe(String grupo) {
		return PELO_ATENDENTE.equals(grupo) || PELO_PAINEL.equals(grupo);
	}

	private final JdbcClient jdbc;

	ContagemDeTransferencias(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * {@code _grupo_da_transferencia}. Só a origem {@code sistema} lê o {@code dados_json}: ilegível, que não é objeto ou com
	 * {@code motivo} lista ou objeto (não hashável) o Python estoura, e aqui é {@link ErroInternoDoPython}.
	 */
	public static String grupoDaTransferencia(String origem, String dadosJson) {
		if ("ia".equals(origem)) {
			return POR_EMPRESA;
		}
		if ("sistema".equals(origem)) {
			Object dados;
			try {
				dados = JsonDoPythonLido.ler(dadosJson == null || dadosJson.isEmpty() ? "{}" : dadosJson);
			}
			catch (RuntimeException ilegivel) {
				throw new ErroInternoDoPython("dados_json ilegível");
			}
			if (!(dados instanceof Map<?, ?> objeto)) {
				throw new ErroInternoDoPython("dados_json não é objeto");
			}
			Object motivo = objeto.get("motivo");
			if (motivo instanceof Map<?, ?> || motivo instanceof List<?>) {
				throw new ErroInternoDoPython("motivo não hashável");
			}
			return motivo instanceof String texto && Transferencias.AUTOMATICAS.containsKey(texto) ? texto : "sistema";
		}
		if ("atendente_mensagem".equals(origem)) {
			return PELO_ATENDENTE;
		}
		return PELO_PAINEL;
	}

	/** {@code contar_transferencias}: por grupo, na ordem da primeira aparição, desde um momento (texto ISO do banco). */
	public Map<String, Integer> contar(Long numeroId, String desde) {
		var sql = new StringBuilder("SELECT e.origem, e.dados_json FROM atendimento_evento e JOIN conversa c ON c.id = e.conversa_id "
				+ "WHERE e.tipo = 'estado_alterado' AND e.para = 'humano'");
		var params = new ArrayList<Object>();
		if (numeroId != null) {
			sql.append(" AND c.numero_id = ?");
			params.add(numeroId);
		}
		if (desde != null) {
			sql.append(" AND e.criado_em >= ?");
			params.add(desde);
		}
		var contagem = new LinkedHashMap<String, Integer>();
		for (String[] ev : jdbc.sql(sql.toString()).params(params)
				.query((rs, i) -> new String[]{rs.getString("origem"), rs.getString("dados_json")}).list()) {
			contagem.merge(grupoDaTransferencia(ev[0], ev[1]), 1, Integer::sum);
		}
		return contagem;
	}
}
