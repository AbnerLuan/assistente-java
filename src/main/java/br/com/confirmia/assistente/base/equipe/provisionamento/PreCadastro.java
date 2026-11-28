package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * O pré-cadastro (spec C, C2, D2, D5 e D16): guarda só nome e e-mail (a senha e os aceites não: quem abre o link escolhe a senha e aceita os termos) em {@code equipe.cadastro} (sem criar cliente) e manda o link de verificação.
 * A ordem: carteiro e cota, aceites, <b>limites de taxa no banco</b>, e por fim a gravação e o e-mail. Nenhuma resposta revela se o e-mail já tem conta: com conta, o e-mail
 * enviado é o de "já tem conta". Se o e-mail não sai, o que o pedido gravou sai; as contagens de taxa ficam. Logs só com ids.
 */
@Component
public class PreCadastro {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final Duration VALIDADE_DO_LINK = Duration.ofHours(24);

	/** O que o formulário de cadastro manda, já validado na borda ({@code email} normalizado como login). */
	public record Pedido(String nome, String email, @Nullable String ip) {

		@Override
		public String toString() {
			return "Pedido[]";
		}
	}

	private final RepositorioDeCadastro repositorio;
	private final LimitesDeTaxa limites;
	private final EnvioDeEmail envio;
	private final LinksDaConta links;
	private final Clock relogio;

	PreCadastro(RepositorioDeCadastro repositorio, LimitesDeTaxa limites, EnvioDeEmail envio, LinksDaConta links, Clock relogio) {
		this.repositorio = repositorio;
		this.limites = limites;
		this.envio = envio;
		this.links = links;
		this.relogio = relogio;
	}

	/**
	 * Registra o cadastro e manda o e-mail. {@code 429} nos limites; {@code 503 email_indisponivel} sem carteiro, sem cota
	 * ou com o provedor fora; {@code 503 cadastro_indisponivel} acima do total diário. Carteiro e cota se conferem <b>antes</b> de contar qualquer tentativa; as contagens de taxa
	 * <b>nunca</b> se desfazem (uma falha do envio não dá tentativas de graça a quem tenta de novo); só o que o pedido gravou (o pré-cadastro e o link) sai quando o e-mail não sai.
	 */
	public void cadastrar(Pedido pedido) {
		if (!envio.disponivel(Classe.CADASTRO)) {
			throw new ErroHttp(503, EnvioDeEmail.INDISPONIVEL);
		}
		String ip = pedido.ip() == null ? "?" : pedido.ip();
		limites.cadastroPorIp(ip);
		limites.emailPorEndereco(pedido.email());
		limites.emailPorIp(ip);
		// O total do dia por último: um IP só não esgota o total de todos antes de bater nos limites dele
		try {
			limites.cadastroNoDia();
		}
		catch (ErroHttp estourou) {
			avisarOLimiteDoDia();
			throw estourou;
		}
		boolean jaTemConta = ContextoDoCliente.global(() -> repositorio.emailTemConta(pedido.email()));
		if (jaTemConta) {
			envio.enviar(ModelosDeEmail.jaTemConta(pedido.email(), links.entrar(), links.esqueci(), "ja-tem-conta:" + CodigoDeUsoUnico.gerar()),
					Classe.CADASTRO);
			LOG.info("Cadastro de e-mail que já tem conta: aviso enviado");
			return;
		}
		gravarEEnviar(pedido);
	}

	/**
	 * O mesmo pedido de verificação outra vez (D5): até 3 por e-mail por hora; o novo link invalida o anterior. Responde sempre igual, exista ou não o pré-cadastro, e o e-mail sai
	 * fora da requisição: nem a resposta nem o tempo dela dizem se o e-mail tem pré-cadastro. As contagens de taxa ficam mesmo se o envio falhar.
	 */
	public void reenviar(String email, @Nullable String ip) {
		if (!envio.disponivel(Classe.CADASTRO)) {
			throw new ErroHttp(503, EnvioDeEmail.INDISPONIVEL);
		}
		limites.emailPorEndereco(email);
		limites.emailPorIp(ip == null ? "?" : ip);
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		var pendente = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.pendenteDoEmail(email, agora.minusHours(48)));
		if (pendente.isEmpty()) {
			return;
		}
		String token = CodigoDeUsoUnico.gerar();
		long codigoId = ContextoDoCliente.naCamadaDaEquipe(() -> {
			repositorio.apagarCodigosNaoUsadosDoCadastro(pendente.get().id());
			return repositorio.inserirCodigo("verificacao", CodigoDeUsoUnico.hash(token), pendente.get().id(), null, null, agora.plus(VALIDADE_DO_LINK), agora);
		});
		envio.enviarEmSegundoPlano(ModelosDeEmail.verificacao(email, pendente.get().nome(), links.verificar(token), "verificacao:" + codigoId), Classe.CADASTRO,
				() -> ContextoDoCliente.naCamadaDaEquipe(() -> {
					repositorio.apagarCodigo(codigoId);
					return null;
				}));
		LOG.info("Pré-cadastro {}: link de verificação reenviado", pendente.get().id());
	}

	/** O total diário estourou (D16): um aviso por dia à equipe (D20), marcado no banco; sem endereço, carteiro ou cota, só o 503 e o WARN de sempre. */
	private void avisarOLimiteDoDia() {
		String dia = LocalDate.now(relogio).toString();
		if (limites.marcarAviso("limite-cadastros:" + dia)) {
			envio.avisarAEquipe(para -> ModelosDeEmail.limiteDeCadastros(para, dia, limites.cadastrosPorDia()));
		}
	}

	private void gravarEEnviar(Pedido pedido) {
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		String token = CodigoDeUsoUnico.gerar();
		long[] ids = ContextoDoCliente.naCamadaDaEquipe(() -> {
			repositorio.apagarNaoVerificadosDoEmail(pedido.email());
			long cadastro = repositorio.inserirCadastro(pedido.nome(), pedido.email(), agora);
			long codigo = repositorio.inserirCodigo("verificacao", CodigoDeUsoUnico.hash(token), cadastro, null, null, agora.plus(VALIDADE_DO_LINK), agora);
			return new long[]{cadastro, codigo};
		});
		try {
			envio.enviar(ModelosDeEmail.verificacao(pedido.email(), pedido.nome(), links.verificar(token), "verificacao:" + ids[1]), Classe.CADASTRO);
		}
		catch (RuntimeException naoSaiu) {
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				repositorio.apagarCadastro(ids[0]);
				return null;
			});
			throw naoSaiu;
		}
		LOG.info("Pré-cadastro {} criado: link de verificação enviado", ids[0]);
	}
}
