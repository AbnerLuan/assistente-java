package br.com.confirmia.assistente.sessao;

import java.time.Clock;
import java.util.Optional;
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
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.equipe.MembroDaEquipe;
import br.com.confirmia.assistente.base.equipe.RegistroDeAcessosDaEquipe;
import br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe;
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
import br.com.confirmia.assistente.base.seguranca.RegistroDeAcessos;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.sessao.infra.RepositorioDeUsuarios;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * O ciclo de sessão do painel (rotas.py:375-410 e 622-697): login, renovar, troca da própria senha e /api/eu. O hash da
 * senha, o token e as senhas nunca vão para log, resposta de erro nem auditoria. Desde a F4 (spec F4, D6 e D7) o dono é o membro {@code dono} da camada da
 * equipe: o login só com a senha confere o hash dele no banco (a {@code ADMIN_PASSWORD} só o cria, na subida), com o mesmo contrato de antes.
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
	private final RepositorioDaEquipe equipe;
	private final RegistroDeAcessos acessos;
	private final RegistroDeAcessosDaEquipe acessosDaEquipe;

	SessaoController(ServicoDeToken token, BloqueioDeLogin bloqueio, RepositorioDeUsuarios usuarios,
			Permissoes permissoes, Perfil perfil, Clock relogio, ResolvedorDoCliente resolvedor, RepositorioDaEquipe equipe,
			RegistroDeAcessos acessos, RegistroDeAcessosDaEquipe acessosDaEquipe) {
		this.token = token;
		this.bloqueio = bloqueio;
		this.usuarios = usuarios;
		this.permissoes = permissoes;
		this.perfil = perfil;
		this.relogio = relogio;
		this.resolvedor = resolvedor;
		this.equipe = equipe;
		this.acessos = acessos;
		this.acessosDaEquipe = acessosDaEquipe;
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
		return loginDoDono(corpo, ip);
	}

	/**
	 * O formulário só com a senha: confere o hash do membro {@code dono} (scrypt, fora da seção crítica do bloqueio; ele é relido depois, como no login de
	 * usuário). Sem dono ativo confere um hash falso (o mesmo custo) e dá o mesmo {@code 401 "Senha errada"}; toda falha conta no bloqueio por IP.
	 */
	private Map<String, String> loginDoDono(ModelosDeSessao.LoginIn corpo, String ip) {
		Optional<MembroDaEquipe> dono = equipe.dono();
		String guardado = dono.isPresent() && dono.get().ativo() ? dono.get().senhaHash() : SenhaScrypt.hashFalso();
		// O scrypt (HMAC) trata "senha" e "senha com NUL no fim" como a mesma chave; a ADMIN_PASSWORD de antes comparava byte a byte e nunca aceitou o NUL, e nenhuma senha de ambiente o tem
		boolean confere = SenhaScrypt.confere(corpo.senha(), guardado) && corpo.senha().indexOf('\0') < 0;
		Optional<MembroDaEquipe> atual = equipe.dono();
		boolean falhou = !confere || atual.isEmpty() || !atual.get().ativo() || !atual.get().senhaHash().equals(guardado);
		if (bloqueio.conferirEContar(ip, null, () -> falhou)) {
			throw new ErroHttp(401, "Senha errada");
		}
		return sessaoDoMembro(atual.get(), ip);
	}

	private Map<String, String> sessaoDoMembro(MembroDaEquipe membro, String ip) {
		equipe.registrarLogin(membro.id());
		acessosDaEquipe.registrar(membro.id(), ip);
		log.info("Sessão aberta pelo membro {} da equipe", membro.id());
		return resposta(token.emitir("e:" + membro.id(), membro.versaoSessao(), null));
	}

	/** A mesma resposta (e o mesmo tempo) para login inexistente, inativo e senha errada; todos contam no bloqueio. */
	private Map<String, String> loginDeUsuario(ModelosDeSessao.LoginIn corpo, String ip) {
		String login = ModelosDeSessao.normalizarLogin(corpo.usuario());
		bloqueio.recusarSeBloqueado(ip, login);
		// A equipe primeiro (os gatilhos da V10 garantem que um login não existe nas duas camadas); um login que não é de membro segue o caminho de sempre.
		// Os dois fazem um scrypt e dão o mesmo 401 (spec F4, D6)
		Optional<MembroDaEquipe> membro = login == null ? Optional.empty() : equipe.porLogin(login);
		if (membro.isPresent()) {
			return conferirLoginDaEquipe(corpo, ip, login, membro.get());
		}
		// O cliente vem do login (função da V6), antes de conferir a senha. Login que não existe não tem cliente: segue sem tocar em tabela de
		// negócio, com o mesmo scrypt e o mesmo 401 (F2b, D10)
		var cliente = resolvedor.doLogin(login);
		if (cliente.isEmpty() || cliente.get().encerrado()) {
			// Cliente encerrado (spec F4, D14): o mesmo 401, com o mesmo custo de scrypt e contando no bloqueio; o suspenso entra
			return conferirLogin(corpo, ip, login, false);
		}
		return ContextoDoCliente.naRota(cliente.get().id(), () -> conferirLogin(corpo, ip, login, true));
	}

	private Map<String, String> conferirLoginDaEquipe(ModelosDeSessao.LoginIn corpo, String ip, String login, MembroDaEquipe membro) {
		// Nenhuma senha passa do máximo nem leva NUL (a chave do HMAC o ignora no fim); o scrypt roda sempre: o mesmo custo em todo resultado
		boolean bate = SenhaScrypt.confere(corpo.senha(), membro.ativo() ? membro.senhaHash() : SenhaScrypt.hashFalso());
		boolean confere = bate && PythonTexto.tamanho(corpo.senha()) <= MAXIMO_SENHA && corpo.senha().indexOf('\0') < 0;
		Optional<MembroDaEquipe> atual = equipe.porLogin(login);
		boolean falhou = !confere || atual.isEmpty() || !atual.get().ativo() || !atual.get().senhaHash().equals(membro.senhaHash());
		bloqueio.conferirEContar(ip, login, () -> falhou);
		if (falhou) {
			throw new ErroHttp(401, ERRO_LOGIN_USUARIO);
		}
		return sessaoDoMembro(atual.get(), ip);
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
		acessos.registrar(atual.get().id(), atual.get().login(), ip);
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
		SessaoDaEquipe doMembro = sessao.equipe();
		if (doMembro != null) {
			// O membro (e o admin de antes da F4, que vale como o dono) renova como e:<id>, com a versão que o banco tem agora
			if (doMembro.comAcesso()) {
				throw ErroHttp.tokenInvalido();
			}
			return resposta(token.emitir("e:" + doMembro.membroId(), sessao.versao(), (long) loginOriginal));
		}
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

		SessaoDaEquipe doMembro = sessao.equipe();
		if (doMembro != null && doMembro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		Long usuarioId = sessao.usuarioId();
		if (doMembro == null && usuarioId == null) {
			throw ErroHttp.tokenInvalido();
		}
		// O membro conta no bloqueio e na regra "igual ao login" pelo login dele, sem o prefixo da auditoria
		String login = doMembro != null ? doMembro.login() : sessao.login();
		String ip = requisicao.getRemoteAddr();
		bloqueio.recusarSeBloqueado(ip, login);
		recusarSenhaFraca(corpo.senhaNova(), login);
		// Sem a linha (excluída ou com a versão já trocada por outro pedido) a sessão não vale mais
		String guardado = (doMembro != null ? equipe.senhaDe(doMembro.membroId(), sessao.versao()) : usuarios.senhaDe(usuarioId, sessao.versao()))
				.orElseThrow(ErroHttp::tokenInvalido);
		boolean confere = SenhaScrypt.confere(corpo.senhaAtual(), guardado);
		boolean errada = bloqueio.conferirEContar(ip, login, () -> !confere);
		if (errada) {
			// 422 e não 401: o 401 encerra a sessão no painel, e a sessão continua valendo
			throw new ErroHttp(422, "A senha atual não confere");
		}
		if (corpo.senhaNova().equals(corpo.senhaAtual())) {
			throw new ErroHttp(422, "A senha nova precisa ser diferente da atual");
		}
		String novoHash = SenhaScrypt.gerarHash(corpo.senhaNova());
		// Só se a sessão ainda é a atual: uma redefinição pelo dono no meio ganha
		boolean trocou = doMembro != null ? equipe.trocarSenha(doMembro.membroId(), sessao.versao(), novoHash)
				: usuarios.trocarSenha(usuarioId, sessao.versao(), novoHash);
		if (!trocou) {
			throw ErroHttp.tokenInvalido();
		}
		String sub;
		if (doMembro != null) {
			log.info("Membro {} da equipe trocou a própria senha", doMembro.membroId());
			sub = "e:" + doMembro.membroId();
		}
		else {
			log.info("Usuário {} do painel trocou a própria senha", usuarioId);
			sub = "u:" + usuarioId;
		}
		return ResponseEntity.ok()
				.header("Cache-Control", "no-store")
				.contentType(MediaType.APPLICATION_JSON)
				.body(resposta(token.emitir(sub, sessao.versao() + 1, null)));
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
