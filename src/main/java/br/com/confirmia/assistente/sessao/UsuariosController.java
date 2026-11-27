package br.com.confirmia.assistente.sessao;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.sessao.infra.RepositorioDeUsuarios;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Os usuários do painel (rotas.py:700-863): só o dono. A senha provisória aparece só na resposta que a cria, nunca no
 * banco (só o hash), em log nem na auditoria; desativar ou redefinir a senha derruba as sessões abertas.
 */
@RestController
class UsuariosController {

	private static final String ROTA = "/api/usuarios";
	private static final String NAO_ENCONTRADO = "Usuário não encontrado";
	private static final SecureRandom ALEATORIO = new SecureRandom();

	private final RepositorioDeUsuarios usuarios;
	private final Permissoes permissoes;

	UsuariosController(RepositorioDeUsuarios usuarios, Permissoes permissoes) {
		this.usuarios = usuarios;
		this.permissoes = permissoes;
	}

	@GetMapping(ROTA)
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	Object listar() {
		return usuarios.listar().stream().map(this::saida).toList();
	}

	@GetMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	Map<String, Object> obter(@PathVariable("id") String idBruto) {
		return saida(existente(idDoCaminho(idBruto)));
	}

	/** Cria com uma senha provisória, mostrada só nesta resposta; o usuário troca no primeiro login. */
	@PostMapping(ROTA)
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDeSessao.lerUsuarioIn(corpoJson, erros);
		erros.lancarSeHouver();

		var grade = gradeValida(corpo.permissoes());
		recusarLoginRepetido(corpo.login(), null);
		String provisoria = gerarSenhaProvisoria();
		String hash = SenhaScrypt.gerarHash(provisoria);
		recusarSurrogate(corpo.nome());
		long id = usuarios.criar(corpo.login(), corpo.nome(), hash, corpo.ativo(), grade);
		if (id == 0) {
			// Outro pedido criou o mesmo login durante o hash
			throw new ErroHttp(409, "Já existe um usuário com esse login");
		}
		var saida = saida(existente(id));
		saida.put("senha_provisoria", provisoria);
		return ResponseEntity.status(HttpStatus.CREATED)
				.header("Cache-Control", "no-store")
				.contentType(MediaType.APPLICATION_JSON)
				.body(saida);
	}

	/**
	 * Atualiza só os campos enviados; `permissoes`, se vier, é a grade inteira. Desativar derruba as sessões abertas do
	 * usuário no pedido seguinte.
	 */
	@PutMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	@ComCorpoJson
	Map<String, Object> atualizar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDeSessao.lerUsuarioUpdate(corpoJson, erros);
		erros.lancarSeHouver();

		var usuario = existente(id);
		var enviados = corpo.enviados();
		Map<String, String> grade = enviados.contains("permissoes") ? gradeValida(corpo.permissoes()) : null;
		var campos = new LinkedHashMap<String, Object>();
		if (enviados.contains("login")) {
			campos.put("login", corpo.login());
		}
		if (enviados.contains("nome")) {
			campos.put("nome", corpo.nome());
		}
		if (enviados.contains("ativo")) {
			campos.put("ativo", corpo.ativo());
		}
		if (campos.containsKey("login")) {
			recusarLoginRepetido(corpo.login(), id);
		}
		if (campos.containsKey("nome")) {
			recusarSurrogate(corpo.nome());
		}
		boolean derrubar = usuario.ativo() && Boolean.FALSE.equals(campos.get("ativo"));
		try {
			usuarios.atualizar(id, campos, derrubar, grade);
		}
		catch (org.springframework.dao.DuplicateKeyException loginRepetido) {
			// Corrida: o login passou a ser de um usuário (ou de um membro da equipe, gatilho da V10) entre a conferência e o UPDATE
			throw new ErroHttp(409, "Já existe um usuário com esse login");
		}
		return saida(existente(id));
	}

	/** As permissões vão junto; a auditoria fica, com o login gravado. */
	@DeleteMapping(ROTA + "/{id}")
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	ResponseEntity<Void> excluir(@PathVariable("id") String idBruto) {
		long id = existente(idDoCaminho(idBruto)).id();
		usuarios.excluir(id);
		return ResponseEntity.noContent().build();
	}

	/** Gera uma senha provisória, mostrada só nesta resposta, e derruba as sessões abertas. */
	@PostMapping(ROTA + "/{id}/senha")
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	ResponseEntity<Map<String, String>> redefinirSenha(@PathVariable("id") String idBruto) {
		long id = existente(idDoCaminho(idBruto)).id();
		String provisoria = gerarSenhaProvisoria();
		if (!usuarios.redefinirSenha(id, SenhaScrypt.gerarHash(provisoria))) {
			throw new ErroHttp(404, NAO_ENCONTRADO);
		}
		return ResponseEntity.ok()
				.header("Cache-Control", "no-store")
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("senha_provisoria", provisoria));
	}

	// --- apoio ---

	/** Nunca o hash nem a versão da sessão. */
	private Map<String, Object> saida(RepositorioDeUsuarios.Usuario usuario) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("id", usuario.id());
		corpo.put("login", usuario.login());
		corpo.put("nome", usuario.nome());
		corpo.put("ativo", usuario.ativo());
		corpo.put("trocar_senha", usuario.trocarSenha());
		corpo.put("criado_em", usuario.criadoEm());
		corpo.put("atualizado_em", usuario.atualizadoEm());
		corpo.put("ultimo_login_em", usuario.ultimoLoginEm());
		corpo.put("permissoes", permissoes.efetivas(usuario.id()));
		return corpo;
	}

	private RepositorioDeUsuarios.Usuario existente(long id) {
		return usuarios.obter(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADO));
	}

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	private void recusarLoginRepetido(String login, Long exceto) {
		if (usuarios.loginExiste(login, exceto)) {
			throw new ErroHttp(409, "Já existe um usuário com esse login");
		}
	}

	/** O SQLite do Python não grava texto com surrogate solto: o bind falha e vira este 422 (main.py:247). */
	private static void recusarSurrogate(String texto) {
		if (PythonTexto.temSurrogateSolto(texto)) {
			throw new ErroHttp(422, "texto com caractere inválido (surrogate)");
		}
	}

	/** 422 para função de outro perfil (ou desconhecida) e para nível que a função não tem; "nenhum" não grava linha. */
	private Map<String, String> gradeValida(Map<String, String> pedida) {
		List<String> doPerfil = permissoes.funcoesDoPerfil();
		List<String> fora = pedida.keySet().stream().filter(funcao -> !doPerfil.contains(funcao)).toList();
		if (!fora.isEmpty()) {
			throw new ErroHttp(422, "Funções que não existem neste painel: "
					+ PythonTexto.reprDaLista(fora.subList(0, Math.min(5, fora.size()))) + ". Existem: "
					+ PythonTexto.reprDaLista(doPerfil));
		}
		var valida = new LinkedHashMap<String, String>();
		pedida.forEach((funcao, nivel) -> {
			if (!nivel.equals("nenhum") && permissoes.tecnicaForaDaInstalacao(funcao)) {
				// Spec P, D5: a função técnica é só da operação; para o usuário de um cliente que não é o da instalação não se grava
				throw new ErroHttp(422, "A função " + funcao + " é técnica e só vale para a equipe");
			}
			List<String> niveis = CatalogoDePermissoes.FUNCOES.get(funcao).niveis();
			if (!nivel.equals("nenhum") && !niveis.contains(nivel)) {
				throw new ErroHttp(422, "A função " + funcao + " não tem o nível " + nivel + ": use nenhum ou "
						+ String.join(" ou ", niveis));
			}
			if (!nivel.equals("nenhum")) {
				valida.put(funcao, nivel);
			}
		});
		return valida;
	}

	/** 16 caracteres de [A-Za-z0-9_-], com pelo menos uma maiúscula: nunca igual a um login (que é minúsculo). */
	private static String gerarSenhaProvisoria() {
		while (true) {
			byte[] bytes = new byte[12];
			ALEATORIO.nextBytes(bytes);
			String senha = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
			if (!senha.toLowerCase(java.util.Locale.ROOT).equals(senha)) {
				return senha;
			}
		}
	}
}
