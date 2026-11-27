package br.com.confirmia.assistente.suporte;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ModoDeAcesso;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.AcessosDaEquipe;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * A faixa do "ver como" (spec Suporte, S3, D8 e D9): as rotas da <b>própria</b> sessão de acesso, as únicas da equipe que a aba nova alcança com o token de acesso (as da F4,
 * como {@code DELETE /api/equipe/acessos/{id}}, seguem recusadas nela com {@code 403 "master"}). Quem não está em sessão de acesso (usuário do painel, membro na instalação dele)
 * recebe {@code 403 "master"}. Só no ATENDIMENTO e só com {@code assistente.suporte.ativo}.
 */
@RestController
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
class AcessoAtualController {

	private static final Logger LOG = LoggerFactory.getLogger(AcessoAtualController.class);
	private static final int MOTIVO_MINIMO = 3;
	private static final int MOTIVO_MAXIMO = 500;
	private static final Set<String> CAMPOS = Set.of("motivo");

	private final AcessosDaEquipe acessos;
	private final ServicoDeToken token;

	AcessoAtualController(AcessosDaEquipe acessos, ServicoDeToken token) {
		this.acessos = acessos;
		this.token = token;
	}

	private static SessaoDaEquipe doAcesso(Sessao sessao) {
		SessaoDaEquipe equipe = sessao.equipe();
		if (equipe == null || !equipe.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		return equipe;
	}

	/** O que a faixa mostra, lido do servidor (nunca do que a aba de origem mandou). */
	@GetMapping("/api/equipe/acesso-atual")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	ResponseEntity<Map<String, Object>> atual(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		SessaoDaEquipe equipe = doAcesso(sessao);
		var atual = acessos.doProprioAcesso(equipe).orElseThrow(() -> new ErroHttp(401, "Token inválido ou expirado"));
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("acesso_id", atual.acesso().id());
		corpo.put("cliente_id", atual.acesso().clienteId());
		corpo.put("cliente_nome", atual.clienteNome());
		corpo.put("modo", atual.acesso().modo().valor());
		corpo.put("expira_em", DateTimeFormatter.ISO_INSTANT.format(atual.acesso().expiraEm()));
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(corpo);
	}

	/** O "Encerrar" da faixa: encerra o próprio acesso (a auditoria do cliente grava o encerramento). */
	@DeleteMapping("/api/equipe/acesso-atual")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	ResponseEntity<Void> encerrar(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		SessaoDaEquipe equipe = doAcesso(sessao);
		if (!acessos.encerrarOProprio(equipe)) {
			throw new ErroHttp(404, "Acesso não encontrado");
		}
		return ResponseEntity.noContent().build();
	}

	/** O "Passar a editar" (D9): motivo de 3 a 500 caracteres, encerra o {@code ver} e abre um {@code editar} novo; devolve o token dele. */
	@PostMapping("/api/equipe/acesso-atual/editar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> passarParaEditar(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		// Quem não está em sessão de acesso recebe o 403 antes de qualquer validação do corpo (como as outras rotas da equipe, que conferem a permissão antes)
		SessaoDaEquipe equipe = doAcesso(sessao);
		var erros = new Erros();
		JsonNode corpo = Pydantic.corpoJson(requisicao, erros);
		String motivo = null;
		if (corpo != null) {
			JsonNode objeto = Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
			if (objeto != null) {
				Pydantic.extraProibido(erros, Pydantic.loc("body"), objeto, CAMPOS);
				JsonNode no = objeto.get("motivo");
				if (no == null) {
					Pydantic.faltando(erros, Pydantic.loc("body", "motivo"));
				}
				else if (!no.isString()) {
					erros.adicionar(Pydantic.loc("body", "motivo"), "Input should be a valid string");
				}
				else {
					motivo = Pydantic.strip(no.asString());
					int tamanho = motivo.codePointCount(0, motivo.length());
					if (tamanho < MOTIVO_MINIMO) {
						erros.adicionar(Pydantic.loc("body", "motivo"), "String should have at least " + MOTIVO_MINIMO + " characters");
					}
					else if (tamanho > MOTIVO_MAXIMO) {
						erros.adicionar(Pydantic.loc("body", "motivo"), "String should have at most " + MOTIVO_MAXIMO + " characters");
					}
				}
			}
		}
		erros.lancarSeHouver();
		if (equipe.modo() == ModoDeAcesso.EDITAR) {
			throw new ErroHttp(409, "ja_em_edicao");
		}
		if (motivo == null) {
			throw new IllegalStateException("Corpo validado sem motivo");
		}
		try {
			var novo = acessos.passarParaEditar(equipe, motivo).orElseThrow(() -> new ErroHttp(401, "Token inválido ou expirado"));
			Instant expira = novo.expiraEm();
			var emitida = token.emitirDeAcesso(equipe.membroId(), sessao.versao(), novo.id(), expira);
			var saida = new LinkedHashMap<String, Object>();
			saida.put("token", emitida.token());
			saida.put("expira_em", emitida.expiraEm());
			saida.put("cliente_id", novo.clienteId());
			saida.put("modo", novo.modo().valor());
			return ResponseEntity.status(HttpStatus.CREATED).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(saida);
		}
		catch (ErroHttp conhecido) {
			throw conhecido;
		}
		catch (RuntimeException falha) {
			// O motivo é texto livre e a mensagem do SQL pode trazê-lo: só tipos e pilha vão ao log, e o detalhe nunca vai à resposta
			LOG.error("Falha ao passar o acesso {} para edição", equipe.acessoId(), PercursoDosClientes.semMensagem(falha));
			throw new ErroHttp(500, "Internal Server Error");
		}
	}
}
