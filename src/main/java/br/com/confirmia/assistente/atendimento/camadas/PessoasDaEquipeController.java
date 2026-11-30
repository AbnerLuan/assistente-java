package br.com.confirmia.assistente.atendimento.camadas;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.LoginDeMembro;
import br.com.confirmia.assistente.base.equipe.PessoasDaEquipe;
import br.com.confirmia.assistente.base.equipe.PessoasDaEquipe.Pessoa;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * A tela Pessoas (spec U5, U24): o dono cria, desativa, reativa e redefine a senha dos membros da equipe do Deu Retorno, que antes só se criavam pela linha de comando
 * ({@code EquipeCli}). Só o dono ({@code 403 "administrador"} aos demais membros, {@code 403 "master"} à sessão de cliente). A senha provisória sai só na resposta que a cria
 * (como em {@code /api/usuarios}), nunca em log, auditoria nem banco (só o hash); o membro a troca no primeiro acesso. O login é único entre membros e usuários (gatilhos da V10) e
 * o dono nunca é desativado nem tem a senha redefinida por aqui.
 */
@RestController
@NoPerfilAtendimento
class PessoasDaEquipeController {

	private static final String MEMBROS = "/api/equipe/membros";
	private static final int MAX_NOME = 80;
	private static final SecureRandom ALEATORIO = new SecureRandom();

	private final PessoasDaEquipe equipe;

	PessoasDaEquipeController(PessoasDaEquipe equipe) {
		this.equipe = equipe;
	}

	private static SessaoDaEquipe dono(HttpServletRequest requisicao) {
		if (requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao sessao && sessao.equipe() != null) {
			if (sessao.equipe().papel() != PapelDaEquipe.DONO) {
				throw new ErroHttp(403, ConfiguracoesDaIa.ADMINISTRADOR);
			}
			return sessao.equipe();
		}
		throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
	}

	private static Map<String, Object> saida(Pessoa m) {
		var s = new LinkedHashMap<String, Object>();
		s.put("id", m.id());
		s.put("login", m.login());
		s.put("nome", m.nome());
		s.put("papel", m.papel());
		s.put("ativo", m.ativo());
		s.put("trocar_senha", m.trocarSenha());
		s.put("ultimo_login_em", m.ultimoLoginEm());
		return s;
	}

	private static JsonNode corpo(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode lido = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		JsonNode objeto = Pydantic.objeto(erros, Pydantic.loc("body"), lido);
		erros.lancarSeHouver();
		return objeto;
	}

	private static long idDoCaminho(String id) {
		var erros = new Erros();
		Long alvo = Pydantic.inteiroDoCaminho(erros, "id", id, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return alvo;
	}

	private Pessoa existente(long id) {
		return equipe.todas().stream().filter(m -> m.id() == id).findFirst().orElseThrow(() -> new ErroHttp(404, "membro_nao_encontrado"));
	}

	private Pessoa doTipoEquipe(long id) {
		var membro = existente(id);
		if (PapelDaEquipe.deValor(membro.papel()) == PapelDaEquipe.DONO) {
			throw new ErroHttp(422, "dono_nao_se_altera");
		}
		return membro;
	}

	/** Cria o membro {@code equipe} com uma senha provisória (mostrada só nesta resposta; a troca é no primeiro acesso). */
	@PostMapping(MEMBROS)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criar(HttpServletRequest requisicao) {
		dono(requisicao);
		JsonNode corpo = corpo(requisicao);
		JsonNode loginBruto = corpo.get("login");
		String login = loginBruto != null && loginBruto.isString() ? LoginDeMembro.normalizar(loginBruto.asString()) : null;
		if (login == null) {
			throw new ErroHttp(422, "login_invalido");
		}
		JsonNode nomeBruto = corpo.get("nome");
		String nome = nomeBruto != null && nomeBruto.isString() ? nomeBruto.asString().strip() : "";
		if (nome.isEmpty() || nome.length() > MAX_NOME || nome.indexOf('\0') >= 0) {
			throw new ErroHttp(422, "nome_invalido");
		}
		if (equipe.loginJaUsado(login)) {
			throw new ErroHttp(409, "login_ja_usado");
		}
		String provisoria = gerarSenhaProvisoria();
		long id;
		try {
			id = equipe.criar(login, nome, SenhaScrypt.gerarHash(provisoria));
		}
		catch (DuplicateKeyException repetido) {
			// O login é de um usuário de painel (gatilho da V10) ou foi criado no meio do pedido
			throw new ErroHttp(409, "login_ja_usado");
		}
		var saida = saida(existente(id));
		saida.put("senha_provisoria", provisoria);
		return ResponseEntity.status(HttpStatus.CREATED).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(saida);
	}

	/** Desativa ou reativa (derruba as sessões abertas do membro). O dono não se desativa. */
	@PutMapping(MEMBROS + "/{id}/ativo")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> ativar(@PathVariable("id") String id, HttpServletRequest requisicao) {
		dono(requisicao);
		long alvo = idDoCaminho(id);
		JsonNode corpo = corpo(requisicao);
		JsonNode ativo = corpo.get("ativo");
		if (ativo == null || !ativo.isBoolean()) {
			throw new ErroHttp(422, "ativo_invalido");
		}
		doTipoEquipe(alvo);
		equipe.mudarAtivo(alvo, ativo.asBoolean());
		return saida(existente(alvo));
	}

	/** Uma senha provisória nova (só nesta resposta); derruba as sessões abertas e o membro a troca no próximo acesso. */
	@PostMapping(MEMBROS + "/{id}/senha")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	ResponseEntity<Map<String, Object>> redefinirSenha(@PathVariable("id") String id, HttpServletRequest requisicao) {
		dono(requisicao);
		long alvo = idDoCaminho(id);
		var membro = doTipoEquipe(alvo);
		if (!membro.ativo()) {
			throw new ErroHttp(422, "membro_inativo");
		}
		String provisoria = gerarSenhaProvisoria();
		if (!equipe.redefinirSenhaProvisoria(alvo, SenhaScrypt.gerarHash(provisoria))) {
			// Não casou: o membro pode ter sido desativado (ou apagado) entre a leitura e o UPDATE; relê para dizer o motivo certo
			if (existente(alvo).ativo()) {
				throw new ErroHttp(409, "tente_de_novo");
			}
			throw new ErroHttp(422, "membro_inativo");
		}
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(Map.of("senha_provisoria", provisoria));
	}

	/** Todos os membros, ativos ou não (a tela Pessoas); o {@code GET /api/equipe/membros} da I2 continua só com os ativos e a permissão de publicar. */
	@GetMapping(MEMBROS + "/todos")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> todos(HttpServletRequest requisicao) {
		dono(requisicao);
		return equipe.todas().stream().map(PessoasDaEquipeController::saida).toList();
	}

	/** 16 caracteres de [A-Za-z0-9_-], com pelo menos uma maiúscula: nunca igual a um login (que é minúsculo). */
	private static String gerarSenhaProvisoria() {
		while (true) {
			byte[] bytes = new byte[12];
			ALEATORIO.nextBytes(bytes);
			String senha = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
			if (!senha.toLowerCase(Locale.ROOT).equals(senha)) {
				return senha;
			}
		}
	}
}
