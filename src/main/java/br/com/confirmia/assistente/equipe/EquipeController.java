package br.com.confirmia.assistente.equipe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ModoDeAcesso;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.equipe.AcessoDaEquipe;
import br.com.confirmia.assistente.base.equipe.AcessosDaEquipe;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * As rotas da equipe Deu Retorno (spec F4, F4b, D9 e D12), só da sessão da equipe na instalação dela (o usuário do painel e a sessão de acesso recebem {@code 403
 * "master"}): a lista de clientes, o acesso a um cliente (que devolve o token de acesso) e o encerramento. O cliente do acesso vem da rota da equipe, nunca do pedido de
 * um usuário; o token que ela emite é o único jeito de a equipe operar um cliente (a abertura fica na auditoria dele). O código é o mesmo nos dois perfis.
 */
@RestController
class EquipeController {

	private static final int MOTIVO_MINIMO = 3;
	private static final int MOTIVO_MAXIMO = 500;
	private static final Set<String> CAMPOS = Set.of("modo", "motivo");

	private final AcessosDaEquipe acessos;
	private final ServicoDeToken token;

	EquipeController(AcessosDaEquipe acessos, ServicoDeToken token) {
		this.acessos = acessos;
		this.token = token;
	}

	@GetMapping("/api/equipe/clientes")
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> clientes() {
		return acessos.clientes().stream().map(c -> {
			var linha = new LinkedHashMap<String, Object>();
			linha.put("id", c.id());
			linha.put("nome", c.nome());
			linha.put("situacao", c.situacao());
			return (Map<String, Object>) linha;
		}).toList();
	}

	@PostMapping("/api/equipe/clientes/{id}/acesso")
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> abrirAcesso(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long clienteId = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		JsonNode corpo = Pydantic.corpoJson(requisicao, erros);
		String modo = null;
		String motivo = null;
		if (corpo != null) {
			JsonNode objeto = Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
			if (objeto != null) {
				Pydantic.extraProibido(erros, Pydantic.loc("body"), objeto, CAMPOS);
				if (objeto.get("modo") == null) {
					Pydantic.faltando(erros, Pydantic.loc("body", "modo"));
				}
				else {
					modo = Pydantic.literal(erros, Pydantic.loc("body", "modo"), objeto.get("modo"), List.of("ver", "editar"));
				}
				JsonNode no = objeto.get("motivo");
				if (no != null && !no.isNull()) {
					if (!no.isString()) {
						erros.adicionar(Pydantic.loc("body", "motivo"), "Input should be a valid string");
					}
					else {
						motivo = Pydantic.strip(no.asString());
						if (motivo.codePointCount(0, motivo.length()) > MOTIVO_MAXIMO) {
							erros.adicionar(Pydantic.loc("body", "motivo"), "String should have at most " + MOTIVO_MAXIMO + " characters");
						}
					}
				}
			}
		}
		if ("editar".equals(modo) && (motivo == null || motivo.codePointCount(0, motivo.length()) < MOTIVO_MINIMO)) {
			// Editar um cliente alheio sem dizer por quê não abre acesso (D11)
			erros.adicionar(Pydantic.loc("body", "motivo"), "String should have at least " + MOTIVO_MINIMO + " characters (required to edit)");
		}
		erros.lancarSeHouver();
		SessaoDaEquipe doMembro = sessao.equipe();
		if (doMembro == null || doMembro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		if (modo == null || clienteId == null) {
			throw new IllegalStateException("Corpo validado sem modo ou cliente");
		}
		ModoDeAcesso modoDeAcesso = ModoDeAcesso.doAcesso(modo);
		String motivoGravado = motivo == null || motivo.isEmpty() ? null : motivo;
		AcessoDaEquipe acesso;
		try {
			acesso = acessos.abrir(doMembro, clienteId, modoDeAcesso, motivoGravado).orElseThrow(() -> new ErroHttp(404, "Cliente não encontrado"));
		}
		catch (ErroHttp conhecido) {
			throw conhecido;
		}
		catch (RuntimeException falha) {
			// Nenhum acesso sem a linha na auditoria do cliente: o acesso gravado já foi encerrado (e a falha, logada) e nenhum token sai. O detalhe nunca vai à resposta
			throw new ErroHttp(500, "Internal Server Error");
		}
		var emitida = token.emitirDeAcesso(doMembro.membroId(), sessao.versao(), acesso.id(), acesso.expiraEm());
		var resposta = new LinkedHashMap<String, Object>();
		resposta.put("token", emitida.token());
		resposta.put("expira_em", emitida.expiraEm());
		resposta.put("cliente_id", acesso.clienteId());
		resposta.put("modo", acesso.modo().valor());
		return ResponseEntity.status(HttpStatus.CREATED).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(resposta);
	}

	@DeleteMapping("/api/equipe/acessos/{id}")
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	ResponseEntity<Void> encerrarAcesso(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long acessoId = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		SessaoDaEquipe doMembro = sessao.equipe();
		if (doMembro == null || doMembro.comAcesso() || acessoId == null) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		if (!acessos.encerrar(doMembro, acessoId)) {
			throw new ErroHttp(404, "Acesso não encontrado");
		}
		return ResponseEntity.noContent().build();
	}
}
