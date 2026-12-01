package br.com.confirmia.assistente.suporte;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.suporte.AtendimentosDeSuporte;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As rotas do suporte da equipe (spec Suporte, S1 e S2, D14): só a sessão da equipe na instalação dela (o usuário do painel e a sessão de acesso recebem {@code 403 "master"}),
 * só no ATENDIMENTO e só com a chave ligada (desligada, o controller não existe e a rota dá 404). Tudo vem da camada da equipe: nenhuma rota entra no contexto de um cliente.
 */
@RestController
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
class SuporteController {

	private static final Logger LOG = LoggerFactory.getLogger(SuporteController.class);
	private static final List<String> SITUACOES = List.of("pendente", "ativo", "suspenso", "encerrado");

	private final ListaDeClientes lista;
	private final FichaDoCliente ficha;
	private final AtendimentosDeSuporte atendimentos;
	private final Clock relogio;
	private final BasesEmBlocoUnico blocoUnico;

	SuporteController(ListaDeClientes lista, FichaDoCliente ficha, AtendimentosDeSuporte atendimentos, Clock relogio, BasesEmBlocoUnico blocoUnico) {
		this.blocoUnico = blocoUnico;
		this.lista = lista;
		this.ficha = ficha;
		this.atendimentos = atendimentos;
		this.relogio = relogio;
	}

	@GetMapping("/api/equipe/suporte/clientes")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> clientes(HttpServletRequest requisicao) {
		var erros = new Erros();
		String situacao = Pydantic.literalDaConsulta(requisicao, erros, "situacao", SITUACOES);
		erros.lancarSeHouver();
		return lista.listar(situacao);
	}

	/** U14: a contagem de contas com a base em bloco único (a Visão geral da equipe); só ids, nomes de cliente e contagens, nunca o texto da base. */
	@GetMapping("/api/equipe/suporte/bases-em-bloco-unico")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> basesEmBlocoUnico() {
		return blocoUnico.contas();
	}

	@GetMapping("/api/equipe/suporte/clientes/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> ficha(@PathVariable("id") String idBruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return ficha.montar(Objects.requireNonNull(id)).orElseThrow(() -> new ErroHttp(404, "Cliente não encontrado"));
	}

	/** O resumo do atendimento é texto livre (D7): nunca vai para log, e este método não o guarda em lugar nenhum além da camada da equipe. */
	@PostMapping("/api/equipe/suporte/clientes/{id}/atendimentos")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> registrarAtendimento(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var novo = corpoJson == null ? null : AtendimentoDeSuporte.ler(corpoJson, erros, relogio);
		erros.lancarSeHouver();
		SessaoDaEquipe doMembro = sessao.equipe();
		if (doMembro == null || doMembro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		var atendimento = Objects.requireNonNull(novo);
		AtendimentosDeSuporte.Registrado registrado;
		try {
			registrado = atendimentos.registrar(Objects.requireNonNull(id), doMembro.membroId(), atendimento.em(), atendimento.canal(), atendimento.minutos(),
					atendimento.resumo()).orElseThrow(() -> new ErroHttp(404, "Cliente não encontrado"));
		}
		catch (ErroHttp conhecido) {
			throw conhecido;
		}
		catch (RuntimeException falha) {
			// A mensagem de uma exceção de SQL pode trazer a linha inteira, com o resumo (D7): só tipos e pilha vão para o log, e a resposta não diz nada
			LOG.error("Falha ao registrar o atendimento de suporte do cliente {}", id, PercursoDosClientes.semMensagem(falha));
			throw new ErroHttp(500, "Internal Server Error");
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("id", registrado.id());
		saida.put("em", registrado.em());
		saida.put("canal", registrado.canal());
		saida.put("minutos", registrado.minutos());
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saida);
	}
}
