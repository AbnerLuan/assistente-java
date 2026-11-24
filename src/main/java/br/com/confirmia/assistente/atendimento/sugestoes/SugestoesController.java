package br.com.confirmia.assistente.atendimento.sugestoes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.indicadores.ContagemDeTransferencias;
import br.com.confirmia.assistente.nucleo.ArredondamentoDoPython;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/** O modo sombra: o que a empresa responderia e a avaliação (rotas.py:638-810). A avaliação grava só duas colunas do pedido. */
@RestController
@NoPerfilAtendimento
class SugestoesController {

	private static final String ROTA = "/api/atendimento/sugestoes";
	private static final int LIMITE_DATA = 40;

	private final JdbcClient jdbc;
	private final SaidaDaSugestao saida;
	private final DesdeDaSugestao desdeDaSugestao;
	private final ContagemDeTransferencias contagem;

	SugestoesController(JdbcClient jdbc, SaidaDaSugestao saida, DesdeDaSugestao desdeDaSugestao, ContagemDeTransferencias contagem) {
		this.jdbc = jdbc;
		this.saida = saida;
		this.desdeDaSugestao = desdeDaSugestao;
		this.contagem = contagem;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_sombra", nivel = "ver")
	List<Map<String, Object>> listar(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		String acao = Pydantic.literalDaConsulta(requisicao, erros, "acao", ModelosDeSugestao.ACOES);
		String avaliacao = Pydantic.literalDaConsulta(requisicao, erros, "avaliacao", ModelosDeSugestao.AVALIACOES);
		Boolean semAvaliacao = Pydantic.booleanoDaConsulta(requisicao, erros, "sem_avaliacao");
		Boolean comErro = Pydantic.booleanoDaConsulta(requisicao, erros, "com_erro");
		String desde = Pydantic.textoDaConsulta(requisicao, erros, "desde", LIMITE_DATA);
		Long limite = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		Long antesDe = Pydantic.inteiroDaConsulta(requisicao, erros, "antes_de", 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var filtros = new ArrayList<String>();
		var params = new ArrayList<Object>();
		if (numeroId != null) {
			filtros.add("c.numero_id = ?");
			params.add(numeroId);
		}
		if (acao != null) {
			filtros.add("p.acao = ?");
			params.add(acao);
		}
		if (avaliacao != null) {
			filtros.add("p.avaliacao = ?");
			params.add(avaliacao);
		}
		if (Boolean.TRUE.equals(semAvaliacao)) {
			filtros.add("p.avaliacao IS NULL");
		}
		if (Boolean.TRUE.equals(comErro)) {
			filtros.add("p.erro IS NOT NULL");
		}
		String inicio = desdeDaSugestao.converter(desde);
		if (inicio != null) {
			filtros.add("p.iniciado_em >= ?");
			params.add(inicio);
		}
		if (antesDe != null) {
			filtros.add("p.id < ?");
			params.add(antesDe);
		}
		params.add(limite == null ? 50L : limite);
		var onde = new StringBuilder();
		filtros.forEach(f -> onde.append(" AND ").append(f));
		var saidas = new ArrayList<Map<String, Object>>();
		for (var p : this.saida.linhas(SaidaDaSugestao.SELECT + onde + " ORDER BY p.id DESC LIMIT ?", params)) {
			saidas.add(this.saida.saida(p));
		}
		return saidas;
	}

	@GetMapping(ROTA + "/resumo")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_sombra", nivel = "ver")
	Map<String, Object> resumo(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		String desde = Pydantic.textoDaConsulta(requisicao, erros, "desde", LIMITE_DATA);
		erros.lancarSeHouver();
		var filtros = new StringBuilder();
		var params = new ArrayList<Object>();
		if (numeroId != null) {
			filtros.append(" AND c.numero_id = ?");
			params.add(numeroId);
		}
		String inicio = desdeDaSugestao.converter(desde);
		if (inicio != null) {
			filtros.append(" AND p.iniciado_em >= ?");
			params.add(inicio);
		}
		var linha = this.saida.linhas("SELECT count(*) AS total, "
				+ "count(*) FILTER (WHERE p.acao = 'responder') AS responder, "
				+ "count(*) FILTER (WHERE p.acao = 'nao_responder') AS nao_responder, "
				+ "count(*) FILTER (WHERE p.acao = 'transferir') AS transferir, "
				+ "count(*) FILTER (WHERE p.erro IS NOT NULL) AS falhas, "
				+ "count(p.avaliacao) AS avaliadas, "
				+ "count(*) FILTER (WHERE p.avaliacao = 'boa') AS boa, "
				+ "count(*) FILTER (WHERE p.avaliacao = 'aceitavel') AS aceitavel, "
				+ "count(*) FILTER (WHERE p.avaliacao = 'ruim') AS ruim, "
				+ "avg(p.duracao_ms) AS duracao_media_ms "
				+ "FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id "
				+ "WHERE p.modo = 'sombra' AND p.concluido_em IS NOT NULL" + filtros, params).getFirst();
		var resumo = new LinkedHashMap<String, Object>(linha);
		Object media = linha.get("duracao_media_ms");
		resumo.put("duracao_media_ms", media == null ? null : ArredondamentoDoPython.inteiro(((Number) media).doubleValue()));
		var porGrupo = contagem.contar(numeroId, inicio);
		var transferencias = new LinkedHashMap<String, Object>();
		transferencias.put("empresa", porGrupo.getOrDefault("ia", 0));
		for (String motivo : List.of("limite_hora", "erro_ia", "muitos_turnos")) {
			transferencias.put(motivo, porGrupo.getOrDefault(motivo, 0));
		}
		resumo.put("transferencias", transferencias);
		return resumo;
	}

	/** Grava (ou troca) a avaliação. Só de pedidos do modo sombra já concluídos. */
	@PostMapping(ROTA + "/{pedido_id}/avaliacao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_sombra", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> avaliar(@PathVariable("pedido_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "pedido_id", idBruto, 1, Long.MAX_VALUE);
		var corpo = ModelosDeSugestao.lerAvaliacaoIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		String nota = corpo.nota() == null || corpo.nota().isEmpty() ? null : corpo.nota();
		int alteradas = jdbc.sql("UPDATE atendimento_pedido SET avaliacao = ?, avaliacao_nota = ? "
				+ "WHERE id = ? AND modo = 'sombra' AND concluido_em IS NOT NULL").params(corpo.avaliacao(), nota, id).update();
		if (alteradas == 0) {
			throw new ErroHttp(404, "Sugestão não encontrada");
		}
		return saida.saida(saida.linhas(SaidaDaSugestao.SELECT + " AND p.id = ?", List.of(id)).getFirst());
	}
}
