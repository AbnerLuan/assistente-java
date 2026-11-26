package br.com.confirmia.assistente.sessao;

import java.security.MessageDigest;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.ResolvedorDoCliente;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.sessao.infra.RepositorioDeUsuarios;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * O ciclo de sessão do painel (rotas.py:375-410 e 622-697): login, renovar, troca da própria senha e /api/eu. O hash da
 * senha, o token e as senhas nunca vão para log, resposta de erro nem auditoria.
 */
@RestController
class SessaoController {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	static final String ERRO_LOGIN_USUARIO = "Usuário ou senha errados";
	private static final int MINIMO_SENHA = 10;
	private static final int MAXIMO_SENHA = 128;
	/** Login no futuro não existe (token adulterado ou relógio errado), com esta folga. */
	private static final long FOLGA_DO_RELOGIO = 5 * 60;
	/** O intervalo de datas do datetime do Python (anos 1 a 9999), em segundos desde a época. */
	private static final double MENOR_EPOCH = -62135596800.0;
	private static final double MAIOR_EPOCH = 253402300799.0;

	private final ServicoDeToken token;
	private final BloqueioDeLogin bloqueio;
	private final RepositorioDeUsuarios usuarios;
	private final Permissoes permissoes;
	private final Perfil perfil;
	private final Clock relogio;
	private final ResolvedorDoCliente resolvedor;
	private final byte[] senhaDoDono;

	SessaoController(ServicoDeToken token, BloqueioDeLogin bloqueio, RepositorioDeUsuarios usuarios,
			Permissoes permissoes, Perfil perfil, Clock relogio, ResolvedorDoCliente resolvedor,
			br.com.confirmia.assistente.base.config.Segredos segredos) {
		String senhaDoDono = segredos.adminPassword();
		// Sem a senha do dono a API toda ficaria desligada (503 no Python): aqui a subida falha, sem o valor na mensagem (D3)
		if (senhaDoDono == null || PythonTexto.strip(senhaDoDono).isEmpty()) {
			throw new IllegalStateException("ADMIN_PASSWORD precisa estar definida: a API não sobe sem a senha do dono");
		}
		this.token = token;
		this.bloqueio = bloqueio;
		this.usuarios = usuarios;
		this.permissoes = permissoes;
		this.perfil = perfil;
		this.relogio = relogio;
		this.resolvedor = resolvedor;
		this.senhaDoDono = SenhaScrypt.bytesDaSenha(senhaDoDono);
	}

	// --- login ---

	@PostMapping("/api/auth/login")
	@SemSessao
	@ComCorpoJson
	Map<String, String> login(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros, false);
		var corpo = ModelosDeSessao.lerLoginIn(corpoJson, erros);
		erros.lancarSeHouver();

		String ip = requisicao.getRemoteAddr();
		bloqueio.recusarSeBloqueado(ip, null);
		if (corpo.usuario() != null && !PythonTexto.strip(corpo.usuario()).isEmpty()) {
			return loginDeUsuario(corpo, ip);
		}
		// Comparação em tempo constante; conferir, comparar e contar na mesma seção crítica (nenhuma tentativa passa do limite)
		byte[] enviada = SenhaScrypt.bytesDaSenha(corpo.senha());
		if (bloqueio.conferirEContar(ip, null, () -> !MessageDigest.isEqual(enviada, senhaDoDono))) {
			throw new ErroHttp(401, "Senha errada");
		}
		return resposta(token.emitir("admin", null, null));
	}

	/** A mesma resposta (e o mesmo tempo) para login inexistente, inativo e senha errada; todos contam no bloqueio. */
	private Map<String, String> loginDeUsuario(ModelosDeSessao.LoginIn corpo, String ip) {
		String login = ModelosDeSessao.normalizarLogin(corpo.usuario());
		bloqueio.recusarSeBloqueado(ip, login);
		// O cliente vem do login (função da V6), antes de conferir a senha. Login que não existe não tem cliente: segue sem tocar em tabela de
		// negócio, com o mesmo scrypt e o mesmo 401 (F2b, D10)
		var cliente = resolvedor.doLogin(login);
		if (cliente.isEmpty()) {
			return conferirLogin(corpo, ip, login, false);
		}
		return ContextoDoCliente.naRota(cliente.get(), () -> conferirLogin(corpo, ip, login, true));
	}

	/** {@code comCliente} falso: o login não tem usuário em cliente nenhum (o 401 de sempre, sem ler o banco, e a falha conta no bloqueio igual). */
	private Map<String, String> conferirLogin(ModelosDeSessao.LoginIn corpo, String ip, String login, boolean comCliente) {
		var usuario = login == null || !comCliente ? java.util.Optional.<RepositorioDeUsuarios.Usuario>empty() : usuarios.paraLogin(login);
		boolean confere;
		if (PythonTexto.tamanho(corpo.senha()) > MAXIMO_SENHA) {
			// Nenhuma senha passa do máximo: não confere, sem o custo do scrypt (nos dois casos)
			confere = false;
		}
		else {
			String guardado = usuario.isPresent() ? usuario.get().senhaHash() : SenhaScrypt.hashFalso();
			confere = SenhaScrypt.confere(corpo.senha(), guardado);
		}
		// De novo depois do scrypt: pedidos em paralelo passaram juntos pela primeira checagem. O usuário é relido
		// (pode ter sido desativado no meio) e a checagem e a contagem da falha são uma operação só
		var atual = login == null || !comCliente || usuario.isEmpty() ? java.util.Optional.<RepositorioDeUsuarios.Usuario>empty()
				: usuarios.paraLogin(login);
		boolean falhou = atual.isEmpty() || !atual.get().ativo() || !confere;
		bloqueio.conferirEContar(ip, login, () -> falhou);
		if (falhou) {
			throw new ErroHttp(401, ERRO_LOGIN_USUARIO);
		}
		usuarios.registrarLogin(atual.get().id());
		log.info("Sessão aberta pelo usuário {} do painel", atual.get().id());
		return resposta(token.emitir("u:" + atual.get().id(), atual.get().versaoSessao(), null));
	}

	// --- renovar ---

	/**
	 * Sessão nova para quem já tem uma válida (o "Continuar conectado"), com o mesmo sub e a mesma versão. O teto de 7 dias
	 * conta do login original (claim login, ou iat nos tokens antigos); não vira linha de auditoria.
	 */
	@PostMapping("/api/auth/renovar")
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, String> renovar(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		JsonNode claims = sessao.claims();
		double loginOriginal = instanteDoLogin(claims);
		var instante = relogio.instant();
		double agora = instante.getEpochSecond() + instante.getNano() / 1e9;
		if (agora - loginOriginal > ServicoDeToken.TETO_DA_SESSAO.toSeconds() || loginOriginal > agora + FOLGA_DO_RELOGIO) {
			throw ErroHttp.tokenInvalido();
		}
		JsonNode v = claims.get("v");
		Long versao = v != null && v.isIntegralNumber() && v.canConvertToLong() ? v.asLong() : null;
		return resposta(token.emitir(claims.get("sub").asString(), versao, (long) loginOriginal));
	}

	/** O `login` do token; sem ele (token de antes da spec 41 do Python), o `iat`. Número fora do calendário é 401. */
	private static double instanteDoLogin(JsonNode claims) {
		for (String chave : new String[]{"login", "iat"}) {
			JsonNode valor = claims.get(chave);
			if (valor != null && valor.isNumber()) {
				double epoch = valor.asDouble();
				if (Double.isNaN(epoch) || epoch < MENOR_EPOCH || epoch > MAIOR_EPOCH) {
					throw ErroHttp.tokenInvalido();
				}
				return epoch;
			}
		}
		throw ErroHttp.tokenInvalido();
	}

	// --- troca da própria senha ---

	/**
	 * Confere a senha atual (contando no bloqueio do login, como uma tentativa), grava a nova, derruba as outras sessões do
	 * usuário e devolve uma sessão nova.
	 */
	@PostMapping("/api/auth/senha")
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	ResponseEntity<Map<String, String>> trocarASenha(HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros, false);
		var corpo = ModelosDeSessao.lerTrocaDeSenha(corpoJson, erros);
		erros.lancarSeHouver();

		if (sessao.dono()) {
			throw new ErroHttp(409, "A senha do administrador é a ADMIN_PASSWORD do .env do servidor: troque lá");
		}
		String ip = requisicao.getRemoteAddr();
		bloqueio.recusarSeBloqueado(ip, sessao.login());
		recusarSenhaFraca(corpo.senhaNova(), sessao.login());
		// Sem a linha (excluída ou com a versão já trocada por outro pedido) a sessão não vale mais
		String guardado = usuarios.senhaDe(sessao.usuarioId(), sessao.versao()).orElseThrow(ErroHttp::tokenInvalido);
		boolean confere = SenhaScrypt.confere(corpo.senhaAtual(), guardado);
		boolean errada = bloqueio.conferirEContar(ip, sessao.login(), () -> !confere);
		if (errada) {
			// 422 e não 401: o 401 encerra a sessão no painel, e a sessão continua valendo
			throw new ErroHttp(422, "A senha atual não confere");
		}
		if (corpo.senhaNova().equals(corpo.senhaAtual())) {
			throw new ErroHttp(422, "A senha nova precisa ser diferente da atual");
		}
		String novoHash = SenhaScrypt.gerarHash(corpo.senhaNova());
		// Só se a sessão ainda é a atual: uma redefinição pelo dono no meio ganha
		if (!usuarios.trocarSenha(sessao.usuarioId(), sessao.versao(), novoHash)) {
			throw ErroHttp.tokenInvalido();
		}
		log.info("Usuário {} do painel trocou a própria senha", sessao.usuarioId());
		return ResponseEntity.ok()
				.header("Cache-Control", "no-store")
				.contentType(MediaType.APPLICATION_JSON)
				.body(resposta(token.emitir("u:" + sessao.usuarioId(), sessao.versao() + 1, null)));
	}

	/** 422 com a regra que falhou, nunca com a senha. */
	private static void recusarSenhaFraca(String senha, String login) {
		int tamanho = PythonTexto.tamanho(senha);
		if (tamanho < MINIMO_SENHA || tamanho > MAXIMO_SENHA) {
			throw new ErroHttp(422, "A senha precisa ter de " + MINIMO_SENHA + " a " + MAXIMO_SENHA + " caracteres");
		}
		if (PythonTexto.casefold(PythonTexto.strip(senha)).equals(PythonTexto.casefold(login))) {
			throw new ErroHttp(422, "A senha não pode ser igual ao login");
		}
	}

	// --- quem está logado ---

	/** As permissões efetivas, já filtradas pelo perfil. O dono leva também o catálogo de funções para a grade de usuários. */
	@GetMapping("/api/eu")
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> eu(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var corpo = new LinkedHashMap<String, Object>();
		if (sessao.dono()) {
			corpo.put("tipo", "master");
			corpo.put("id", null);
			corpo.put("login", null);
			corpo.put("nome", "Administrador");
			corpo.put("trocar_senha", false);
			corpo.put("perfil", perfil.nome());
			corpo.put("permissoes", permissoes.doMaster());
			corpo.put("funcoes", permissoes.catalogoDoPerfil());
			return corpo;
		}
		corpo.put("tipo", "usuario");
		corpo.put("id", sessao.usuarioId());
		corpo.put("login", sessao.login());
		corpo.put("nome", sessao.nome());
		corpo.put("trocar_senha", sessao.trocarSenha());
		corpo.put("perfil", perfil.nome());
		corpo.put("permissoes", permissoes.efetivas(sessao.usuarioId()));
		return corpo;
	}

	private static Map<String, String> resposta(ServicoDeToken.Emitida emitida) {
		var corpo = new LinkedHashMap<String, String>();
		corpo.put("token", emitida.token());
		corpo.put("expira_em", emitida.expiraEm());
		return corpo;
	}
}
