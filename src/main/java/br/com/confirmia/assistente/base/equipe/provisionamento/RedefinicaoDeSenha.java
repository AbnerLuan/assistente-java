package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * "Esqueci a senha" e a redefinição (spec C, C2, D6): o pedido responde sempre igual, exista ou não o e-mail; com identidade de e-mail <b>verificada</b>, manda um link de 1 hora e de uso
 * único. Redefinir grava o hash, sobe a {@code versao_sessao} (derruba as sessões abertas) e <b>não</b> abre sessão. O mesmo caminho serve ao convite da ativação pela equipe (D12). As regras de
 * senha são as de hoje (10 a 128 caracteres, diferente do login). Vale só para usuário com e-mail verificado; membro da equipe usa a CLI da F4.
 */
@Component
public class RedefinicaoDeSenha {

	static final int MINIMO_DA_SENHA = 10;
	static final int MAXIMO_DA_SENHA = 128;
	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final Duration VALIDADE_DO_LINK = Duration.ofHours(1);

	private final RepositorioDeCadastro repositorio;
	private final LimitesDeTaxa limites;
	private final EnvioDeEmail envio;
	private final LinksDaConta links;
	private final Clock relogio;

	RedefinicaoDeSenha(RepositorioDeCadastro repositorio, LimitesDeTaxa limites, EnvioDeEmail envio, LinksDaConta links, Clock relogio) {
		this.repositorio = repositorio;
		this.limites = limites;
		this.envio = envio;
		this.links = links;
		this.relogio = relogio;
	}

	/**
	 * O pedido de "esqueci a senha". {@code 503 email_indisponivel} sem carteiro ou sem cota e {@code 429} nos limites (os dois conferidos antes de procurar a conta, então não dependem
	 * de o e-mail existir); fora isso a resposta é sempre a mesma e o e-mail sai <b>fora da requisição</b>: nem a falha do envio nem o tempo dele denunciam quem tem conta. As contagens
	 * de taxa ficam mesmo se o envio falhar.
	 */
	public void esqueci(String email, @Nullable String ip) {
		if (!envio.disponivel(Classe.CADASTRO)) {
			throw new ErroHttp(503, EnvioDeEmail.INDISPONIVEL);
		}
		limites.emailPorEndereco(email);
		limites.emailPorIp(ip == null ? "?" : ip);
		var cliente = ContextoDoCliente.global(() -> repositorio.clienteDaIdentidade(email));
		if (cliente.isEmpty()) {
			return;
		}
		long clienteId = cliente.get();
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		long usuarioId = ContextoDoCliente.naCamadaDaEquipe(
				() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> repositorio.usuarioDoEmailVerificado(email).orElse(0L)));
		if (usuarioId == 0L) {
			return;
		}
		String token = CodigoDeUsoUnico.gerar();
		long codigoId = ContextoDoCliente.naCamadaDaEquipe(() -> {
			repositorio.apagarRedefinicoesNaoUsadasDoUsuario(clienteId, usuarioId);
			return repositorio.inserirCodigo("redefinicao", CodigoDeUsoUnico.hash(token), null, clienteId, usuarioId, agora.plus(VALIDADE_DO_LINK), agora);
		});
		envio.enviarEmSegundoPlano(ModelosDeEmail.redefinicao(email, links.senha(token), "redefinicao:" + codigoId), Classe.CADASTRO,
				() -> ContextoDoCliente.naCamadaDaEquipe(() -> {
					repositorio.apagarCodigo(codigoId);
					return null;
				}));
		LOG.info("Usuário {} do cliente {}: link de redefinição pedido", usuarioId, clienteId);
	}

	/**
	 * Troca a senha com o token do link. {@code 422} se a senha não serve (tamanho ou igual ao login); {@code 410} se o link não vale. Verdadeiro quando trocou (o token não vale de
	 * novo, as sessões abertas caem).
	 */
	public void redefinir(String token, String senha) {
		int tamanho = PythonTexto.tamanho(senha);
		if (tamanho < MINIMO_DA_SENHA || tamanho > MAXIMO_DA_SENHA) {
			throw new ErroHttp(422, "A senha precisa ter de " + MINIMO_DA_SENHA + " a " + MAXIMO_DA_SENHA + " caracteres");
		}
		if (!CodigoDeUsoUnico.formaValida(token)) {
			throw linkVencido();
		}
		String hash = CodigoDeUsoUnico.hash(token);
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		var alvo = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.alvoDoCodigo(hash, agora));
		if (alvo.isEmpty()) {
			throw linkVencido();
		}
		String login = ContextoDoCliente.naCamadaDaEquipe(
				() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(alvo.get().clienteId()), () -> repositorio.loginDoUsuario(alvo.get().usuarioId())));
		if (PythonTexto.casefold(PythonTexto.strip(senha)).equals(PythonTexto.casefold(login))) {
			throw new ErroHttp(422, "A senha não pode ser igual ao login");
		}
		String novoHash = SenhaScrypt.gerarHash(senha);
		boolean trocou = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.redefinir(hash, novoHash, agora));
		if (!trocou) {
			throw linkVencido();
		}
		LOG.info("Usuário {} do cliente {} redefiniu a senha", alvo.get().usuarioId(), alvo.get().clienteId());
	}

	private static ErroHttp linkVencido() {
		return new ErroHttp(410, "link_vencido");
	}
}
