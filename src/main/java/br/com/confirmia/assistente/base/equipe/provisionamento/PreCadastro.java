package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.Duration;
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
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import tools.jackson.databind.json.JsonMapper;

/**
 * O pré-cadastro (spec C, C2, D2, D5 e D16): guarda nome, e-mail, hash da senha e aceites em {@code equipe.cadastro} (sem criar cliente) e manda o link de verificação.
 * A ordem existe por causa do custo: carteiro ligado, aceites conferidos, <b>limites de taxa no banco</b>, só então o scrypt, e por fim a gravação e o e-mail. Nenhuma resposta
 * revela se o e-mail já tem conta: com conta, o scrypt roda igual e o e-mail enviado é o de "já tem conta". Se o e-mail não sai, nada fica gravado nem contado que impeça tentar
 * de novo. Logs só com ids.
 */
@Component
public class PreCadastro {

	/** Os documentos que se aceitam no cadastro (D8): o resto vem no envio do formulário de ativação. */
	public static final List<String> DOCUMENTOS_DO_CADASTRO = List.of("termos-de-uso", "privacidade");
	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Duration VALIDADE_DO_LINK = Duration.ofHours(24);
	private static final int LIMITE_DO_AGENTE = 300;

	/** Um documento que a pessoa marcou como aceito. */
	public record AceiteDoPedido(String documento, String versao) {
	}

	/** O que o formulário de cadastro manda, já validado na borda ({@code email} normalizado como login). */
	public record Pedido(String nome, String email, String senha, List<AceiteDoPedido> aceites, @Nullable String ip, @Nullable String agente) {

		@Override
		public String toString() {
			return "Pedido[]";
		}
	}

	private final RepositorioDeCadastro repositorio;
	private final LimitesDeTaxa limites;
	private final EnvioDeEmail envio;
	private final DocumentosVigentes termos;
	private final LinksDaConta links;
	private final Clock relogio;

	PreCadastro(RepositorioDeCadastro repositorio, LimitesDeTaxa limites, EnvioDeEmail envio, DocumentosVigentes termos, LinksDaConta links, Clock relogio) {
		this.repositorio = repositorio;
		this.limites = limites;
		this.envio = envio;
		this.termos = termos;
		this.links = links;
		this.relogio = relogio;
	}

	/**
	 * Registra o cadastro e manda o e-mail. {@code 422} se faltar aceite ou a versão não for a vigente; {@code 429} nos limites; {@code 503 email_indisponivel} sem carteiro, sem cota
	 * ou com o provedor fora; {@code 503 cadastro_indisponivel} acima do total diário.
	 */
	public void cadastrar(Pedido pedido) {
		if (!envio.ligado()) {
			throw new ErroHttp(503, EnvioDeEmail.INDISPONIVEL);
		}
		var aceites = conferirOsAceites(pedido.aceites());
		String ip = pedido.ip() == null ? "?" : pedido.ip();
		var contagens = new ArrayList<Long>();
		try {
			contagens.add(limites.cadastroPorIp(ip));
			contagens.add(limites.cadastroNoDia());
			contagens.add(limites.emailPorEndereco(pedido.email()));
			contagens.add(limites.emailPorIp(ip));
			// Depois dos limites: é o scrypt que custa CPU, e os dois caminhos (conta nova e conta que já existe) o pagam igual
			String hash = SenhaScrypt.gerarHash(pedido.senha());
			boolean jaTemConta = ContextoDoCliente.global(() -> repositorio.emailTemConta(pedido.email()));
			if (jaTemConta) {
				envio.enviar(ModelosDeEmail.jaTemConta(pedido.email(), links.entrar(), links.esqueci(), "ja-tem-conta:" + CodigoDeUsoUnico.gerar()),
						Classe.CADASTRO);
				LOG.info("Cadastro de e-mail que já tem conta: aviso enviado");
				return;
			}
			gravarEEnviar(pedido, hash, aceites);
		}
		catch (RuntimeException falhou) {
			// Nada foi gasto: nem o e-mail saiu, nem a conta nasceu. O pedido não pode contar contra quem vai tentar de novo
			limites.desfazer(contagens);
			throw falhou;
		}
	}

	/** O mesmo pedido de verificação outra vez (D5): até 3 por e-mail por hora; o novo link invalida o anterior. Sempre a mesma resposta, exista ou não o pré-cadastro. */
	public void reenviar(String email, @Nullable String ip) {
		if (!envio.ligado()) {
			throw new ErroHttp(503, EnvioDeEmail.INDISPONIVEL);
		}
		var contagens = new ArrayList<Long>();
		try {
			contagens.add(limites.emailPorEndereco(email));
			contagens.add(limites.emailPorIp(ip == null ? "?" : ip));
			OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
			var pendente = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.pendenteDoEmail(email, agora.minusHours(48)));
			if (pendente.isEmpty()) {
				return;
			}
			String token = CodigoDeUsoUnico.gerar();
			long codigoId = ContextoDoCliente.naCamadaDaEquipe(() -> {
				repositorio.apagarCodigosNaoUsadosDoCadastro(pendente.get().id());
				return repositorio.inserirCodigo("verificacao", CodigoDeUsoUnico.hash(token), pendente.get().id(), null, null, agora.plus(VALIDADE_DO_LINK),
						agora);
			});
			try {
				envio.enviar(ModelosDeEmail.verificacao(email, pendente.get().nome(), links.verificar(token), "verificacao:" + codigoId), Classe.CADASTRO);
			}
			catch (RuntimeException naoSaiu) {
				ContextoDoCliente.naCamadaDaEquipe(() -> {
					repositorio.apagarCodigo(codigoId);
					return null;
				});
				throw naoSaiu;
			}
			LOG.info("Pré-cadastro {}: link de verificação reenviado", pendente.get().id());
		}
		catch (RuntimeException falhou) {
			limites.desfazer(contagens);
			throw falhou;
		}
	}

	private void gravarEEnviar(Pedido pedido, String hash, List<Map<String, String>> aceites) {
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		var aceitesJson = new ArrayList<Map<String, String>>();
		for (var a : aceites) {
			var item = new LinkedHashMap<>(a);
			item.put("aceito_em", agora.toString());
			aceitesJson.add(item);
		}
		String token = CodigoDeUsoUnico.gerar();
		long[] ids = ContextoDoCliente.naCamadaDaEquipe(() -> {
			repositorio.apagarNaoVerificadosDoEmail(pedido.email());
			long cadastro = repositorio.inserirCadastro(pedido.nome(), pedido.email(), hash, JSON.writeValueAsString(aceitesJson), pedido.ip(),
					cortar(pedido.agente()), agora);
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

	/** Os aceites do cadastro com o hash do texto vigente: exatamente os documentos do cadastro, cada um na versão vigente, sem repetir. */
	private List<Map<String, String>> conferirOsAceites(List<AceiteDoPedido> pedidos) {
		var vistos = new HashSet<String>();
		var resultado = new ArrayList<Map<String, String>>();
		for (AceiteDoPedido pedido : pedidos) {
			var vigente = termos.vigente(pedido.documento());
			if (!DOCUMENTOS_DO_CADASTRO.contains(pedido.documento()) || vigente.isEmpty() || !vigente.get().versao().equals(pedido.versao())
					|| !vistos.add(pedido.documento())) {
				throw new ErroHttp(422, "Os aceites do cadastro são " + String.join(" e ", DOCUMENTOS_DO_CADASTRO) + ", na versão vigente, uma vez cada");
			}
			var item = new LinkedHashMap<String, String>();
			item.put("documento", pedido.documento());
			item.put("versao", pedido.versao());
			item.put("sha256", vigente.get().sha256());
			resultado.add(item);
		}
		if (!vistos.containsAll(DOCUMENTOS_DO_CADASTRO)) {
			throw new ErroHttp(422, "Aceite os " + String.join(" e ", DOCUMENTOS_DO_CADASTRO) + " para criar a conta");
		}
		return resultado;
	}

	private static @Nullable String cortar(@Nullable String texto) {
		if (texto == null || texto.codePointCount(0, texto.length()) <= LIMITE_DO_AGENTE) {
			return texto;
		}
		return texto.substring(0, texto.offsetByCodePoints(0, LIMITE_DO_AGENTE));
	}
}
