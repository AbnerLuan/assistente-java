package br.com.confirmia.assistente.central;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.nucleo.FromIsoFormat;
import br.com.confirmia.assistente.nucleo.PythonTexto;
import tools.jackson.databind.JsonNode;

/** Resumo, catálogo, carteira e as sete consultas da RN-97 (central.py:569-850, e as linhas das tarefas, :986-1016). */
final class ConsultasDaCentral {

	static final List<String> ESCOPOS = List.of("financas", "saude", "tudo");
	private static final int LIMITE_DADOS = 6000;
	private static final int LIMITE_ITENS_PENDENCIAS = 50;
	private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
	private static final DateTimeFormatter HORA_LOCAL = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

	private final ClienteDaCentral cliente;

	ConsultasDaCentral(ClienteDaCentral cliente) {
		this.cliente = cliente;
	}

	/** {@code _consultar}: o dict da resposta, ou o erro da Central. */
	Map<String, Object> consultar(String caminho, Map<String, String> params) {
		var resposta = cliente.chamar("GET", caminho, caminho, null, params, null, null, false);
		if (resposta.status() >= 400) {
			throw new ErroCentral(TextoDoErro.de(resposta.mapa(), resposta.status()));
		}
		return resposta.mapa();
	}

	/** A verdade do Python para o que o modelo manda em {@code data}. */
	private static boolean verdadeiro(JsonNode valor) {
		if (valor == null || valor.isNull()) {
			return false;
		}
		if (valor.isBoolean()) {
			return valor.booleanValue();
		}
		if (valor.isString()) {
			return !valor.asString().isEmpty();
		}
		if (valor.isIntegralNumber()) {
			return valor.bigIntegerValue().signum() != 0;
		}
		if (valor.isNumber()) {
			return valor.doubleValue() != 0;
		}
		return valor.size() > 0;
	}

	String resumo(JsonNode escopo, JsonNode data) {
		if (escopo == null || !escopo.isString() || !ESCOPOS.contains(escopo.asString())) {
			throw new ErroCentral("Escopo inválido: use " + String.join(", ", ESCOPOS) + ".");
		}
		var params = new LinkedHashMap<String, String>();
		params.put("escopo", escopo.asString());
		if (verdadeiro(data)) {
			params.put("data", PyValor.str(data));
		}
		var corpo = consultar("/resumo", params);
		String texto = PyValor.texto(corpo.get("texto"));
		if (texto.isEmpty()) {
			texto = PyValor.dumps(corpo, false, ", ", ": ", false, true);
		}
		var tarefas = PyValor.mapa(corpo.get("tarefas"));
		var linhas = linhasDasPendencias(tarefas.get("itens"));
		if (!linhas.isEmpty()) {
			texto += "\n\nTarefas atrasadas e de hoje (o id serve para central_pendencia_concluir, central_pendencia_reabrir e central_pendencia_editar):\n" + String.join("\n", linhas);
		}
		return texto;
	}

	String catalogo() {
		var corpo = consultar("/catalogo", null);
		var linhas = new ArrayList<String>();
		var categorias = new ArrayList<Map<String, Object>>();
		for (Object c : PyValor.lista(corpo.get("categorias"))) {
			if (c instanceof Map<?, ?> && !PyValor.texto(PyValor.mapa(c).get("nome")).isEmpty()) {
				categorias.add(PyValor.mapa(c));
			}
		}
		String[][] tipos = { { "DESPESA", "Categorias de despesa" }, { "RECEITA", "Categorias de receita" } };
		for (String[] tipo : tipos) {
			var nomes = new ArrayList<String>();
			for (var c : categorias) {
				if (tipo[0].equals(c.get("tipo"))) {
					nomes.add(!PyValor.texto(c.get("grupo")).isEmpty() ? c.get("nome") + " (" + c.get("grupo") + ")" : (String) c.get("nome"));
				}
			}
			if (!nomes.isEmpty()) {
				linhas.add(tipo[1] + ": " + String.join("; ", nomes));
			}
		}
		var contas = new ArrayList<String>();
		for (Object c : PyValor.lista(corpo.get("contas"))) {
			if (c instanceof Map<?, ?> && !PyValor.texto(PyValor.mapa(c).get("nome")).isEmpty()) {
				var conta = PyValor.mapa(c);
				contas.add(conta.get("nome") + " -> " + PyValor.str(conta.get("categoria")) + " ("
						+ PyValor.texto(conta.get("tipo")).toLowerCase(java.util.Locale.ROOT) + ")");
			}
		}
		if (!contas.isEmpty()) {
			linhas.add("Contas do orçamento (conta -> categoria): " + String.join("; ", contas));
		}
		String[][] listas = { { "modalidades", "Modalidades de treino" }, { "tiposEstudo", "Tipos de estudo" },
				{ "formasPagamento", "Formas de pagamento" } };
		for (String[] lista : listas) {
			var nomes = PyValor.nomes(corpo.get(lista[0]));
			if (!nomes.isEmpty()) {
				linhas.add(lista[1] + ": " + String.join(", ", nomes));
			}
		}
		var ativos = new ArrayList<String>();
		for (Object a : PyValor.lista(corpo.get("ativos"))) {
			if (a instanceof Map<?, ?> && !PyValor.texto(PyValor.mapa(a).get("codigo")).isEmpty()) {
				var ativo = PyValor.mapa(a);
				String nome = PyValor.texto(ativo.get("nome"));
				String classe = PyValor.texto(ativo.get("classe"));
				String precificacao = PyValor.texto(ativo.get("precificacao"));
				ativos.add(PythonTexto.strip((String) ativo.get("codigo")) + (nome.isEmpty() ? "" : " (" + nome + ")") + ", "
						+ (classe.isEmpty() ? "?" : classe) + ", " + (precificacao.isEmpty() ? "?" : precificacao));
			}
		}
		if (!ativos.isEmpty()) {
			linhas.add("Ativos da carteira (código, nome, classe, precificação): " + String.join("; ", ativos));
		}
		return linhas.isEmpty() ? "A Central devolveu o catálogo vazio." : String.join("\n", linhas);
	}

	String carteira(JsonNode atualizar) {
		// O modelo às vezes manda o booleano como texto
		Map<String, String> params = null;
		if (PythonTexto.strip(PyValor.str(atualizar)).toLowerCase(java.util.Locale.ROOT).equals("false")) {
			params = Map.of("atualizar", "false");
		}
		var resposta = cliente.chamar("GET", "/carteira", "/carteira", null, params, null, null, false);
		if (resposta.status() == 404) {
			// Central antiga, de antes do endpoint da carteira
			return "A consulta da carteira ainda não está disponível na Central.";
		}
		if (resposta.status() >= 400) {
			throw new ErroCentral(TextoDoErro.de(resposta.mapa(), resposta.status()));
		}
		return TextoDaCarteira.de(resposta.mapa());
	}

	/** {@code _consultar_nova}: 404 é "ainda não disponível"; o resto, o texto e os dados. */
	String consultaNova(String caminho, Map<String, String> params) {
		var resposta = cliente.chamar("GET", caminho, caminho, null, params == null || params.isEmpty() ? null : params, null, null, false);
		if (resposta.status() == 404) {
			// Central de antes da RN-97
			return "Essa consulta ainda não está disponível na Central.";
		}
		if (resposta.status() >= 400) {
			throw new ErroCentral(TextoDoErro.de(resposta.mapa(), resposta.status()));
		}
		return textoEDados(resposta.mapa());
	}

	static String textoEDados(Map<String, Object> corpo) {
		String texto = PyValor.texto(corpo.get("texto"));
		var resto = new LinkedHashMap<String, Object>();
		corpo.forEach((k, v) -> {
			if (!k.equals("texto")) {
				resto.put(k, v);
			}
		});
		if (resto.isEmpty()) {
			return texto.isEmpty() ? "A Central não devolveu dados para essa consulta." : texto;
		}
		String dados = json(resto);
		String nota = "";
		if (PythonTexto.tamanho(dados) > LIMITE_DADOS) {
			var corte = cortarListas(resto);
			if (corte.omitidos > 0) {
				dados = json(corte.dados);
				nota = " (" + corte.omitidos + " itens não mostrados: refine a busca)";
			}
			if (PythonTexto.tamanho(dados) > LIMITE_DADOS) {
				// Só os dados são cortados: o texto da Central chega inteiro
				dados = dados.substring(0, dados.offsetByCodePoints(0, LIMITE_DADOS)) + "… (cortado)";
			}
		}
		dados += nota;
		return texto.isEmpty() ? "Dados: " + dados : texto + "\n\nDados: " + dados;
	}

	private static String json(Object valor) {
		return PyValor.dumps(valor, false, ",", ":", false, true);
	}

	private record Corte(Map<String, Object> dados, int omitidos) {
	}

	/** Corta as listas de itens só em fronteira de item: um id partido faria o modelo editar o item errado (central.py:748-768). */
	private static Corte cortarListas(Map<String, Object> resto) {
		var listas = new ArrayList<String>();
		resto.forEach((k, v) -> {
			if (v instanceof List<?> l && !l.isEmpty() && l.stream().allMatch(i -> i instanceof Map<?, ?>)) {
				listas.add(k);
			}
		});
		if (listas.isEmpty()) {
			return new Corte(resto, 0);
		}
		var vazio = new LinkedHashMap<String, Object>();
		resto.forEach((k, v) -> vazio.put(k, listas.contains(k) ? List.of() : v));
		int folga = LIMITE_DADOS - PythonTexto.tamanho(json(vazio));
		var novo = new LinkedHashMap<String, Object>(vazio);
		int omitidos = 0;
		for (String chave : listas) {
			var itens = (List<?>) resto.get(chave);
			var mantidos = new ArrayList<Object>();
			int usado = 0;
			for (Object item : itens) {
				int tamanho = PythonTexto.tamanho(json(item)) + (mantidos.isEmpty() ? 0 : 1);
				if (usado + tamanho > folga) {
					break;
				}
				mantidos.add(item);
				usado += tamanho;
			}
			folga -= usado;
			novo.put(chave, mantidos);
			omitidos += itens.size() - mantidos.size();
		}
		return new Corte(novo, omitidos);
	}

	/** lembrarEm da Central (um instante) no horário de São Paulo; sem fuso, vale o de São Paulo; o que não lê volta cru. */
	static String horaLocal(Object valor) {
		if (!(valor instanceof String texto) || PythonTexto.strip(texto).isEmpty()) {
			return null;
		}
		String aparado = PythonTexto.strip(texto);
		FromIsoFormat.Momento momento;
		try {
			momento = FromIsoFormat.ler(aparado);
		}
		catch (IllegalArgumentException naoLe) {
			return aparado;
		}
		return HORA_LOCAL.format(FromIsoFormat.noFuso(momento, FUSO));
	}

	static List<String> linhasDasPendencias(Object itens) {
		var pendencias = new ArrayList<Map<String, Object>>();
		for (Object p : PyValor.lista(itens)) {
			if (p instanceof Map<?, ?>) {
				pendencias.add(PyValor.mapa(p));
			}
		}
		var linhas = new ArrayList<String>();
		for (var p : pendencias.subList(0, Math.min(pendencias.size(), LIMITE_ITENS_PENDENCIAS))) {
			Object id = GravacaoNaCentral.idDe(p);
			String titulo = PyValor.texto(p.get("texto"));
			if (titulo.isEmpty()) {
				titulo = PyValor.texto(p.get("titulo"));
			}
			if (titulo.isEmpty()) {
				titulo = "?";
			}
			var partes = new ArrayList<String>();
			partes.add("- id " + (id != null ? id : "?") + ": " + titulo);
			if ("FEITO".equals(p.get("status"))) {
				partes.add("feita");
			}
			if (!PyValor.texto(p.get("observacao")).isEmpty()) {
				partes.add("observação: " + PyValor.texto(p.get("observacao")));
			}
			String lembrete = horaLocal(p.get("lembrarEm"));
			if (lembrete != null && !lembrete.isEmpty()) {
				partes.add("lembrete: " + lembrete);
			}
			linhas.add(String.join("; ", partes));
		}
		if (pendencias.size() > LIMITE_ITENS_PENDENCIAS) {
			linhas.add("… e mais " + (pendencias.size() - LIMITE_ITENS_PENDENCIAS));
		}
		return linhas;
	}
}
