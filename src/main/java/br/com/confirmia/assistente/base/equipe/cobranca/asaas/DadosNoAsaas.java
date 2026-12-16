package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cadastral.RepositorioDosDados;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Os dados cadastrais no Asaas (spec D, D1, item 10): o corpo do cliente (nome, documento, e-mail, telefone, CEP, número e complemento) para a criação e a atualização, e a
 * atualização que acompanha cada versão nova de cliente já ligado. A falha do Asaas não desfaz a versão: fica a pendência ({@code equipe.conta.dados_no_asaas_pendente}) e a equipe
 * repete. Nada do corpo vai a log. Só com {@code assistente.cobranca.asaas.ativo}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class DadosNoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	/** Um envio por vez por cliente: a leitura da versão vigente e o POST acontecem sob o mesmo lock, então um envio atrasado nunca leva dado mais velho que o de outro. */
	private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.locks.ReentrantLock> travas = new java.util.concurrent.ConcurrentHashMap<>();
	private final ClienteDoAsaas asaas;
	private final RepositorioDosDados dados;

	DadosNoAsaas(ClienteDoAsaas asaas, RepositorioDosDados dados) {
		this.asaas = asaas;
		this.dados = dados;
	}

	/**
	 * O corpo do cliente no Asaas: {@code name} = {@code nome_legal} (ou {@code nome_do_negocio}, ou a razão social da conta), {@code cpfCnpj} e {@code email} da versão (ou da conta) e,
	 * quando existem, {@code mobilePhone}, {@code postalCode}, {@code addressNumber} e {@code addressComplement}. Chamar na camada da equipe.
	 */
	static Map<String, Object> corpoDoCliente(RepositorioDoAsaas.Conta conta, @Nullable Map<String, @Nullable String> versao) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("name",
				primeiro(versao == null ? null : versao.get("nome_legal"), versao == null ? null : versao.get("nome_do_negocio"), conta.razaoSocial()));
		corpo.put("cpfCnpj", primeiro(versao == null ? null : versao.get("documento"), conta.documento()).replaceAll("[^0-9A-Za-z]", ""));
		corpo.put("email", primeiro(versao == null ? null : versao.get("email_fiscal"), conta.emailCobranca()));
		if (versao != null) {
			colocarTelefone(corpo, normalizarTelefone(versao.get("responsavel_telefone")));
			colocar(corpo, "postalCode", versao.get("cep"));
			colocar(corpo, "addressNumber", versao.get("numero"));
			colocar(corpo, "addressComplement", versao.get("complemento"));
		}
		return corpo;
	}

	/**
	 * O celular como o Asaas aceita (DAS3.3), normalizado num lugar só: só dígitos ASCII, sem máscara; com 12 ou 13 dígitos começando em 55, sem o código do país. {@code null} se não sobrar
	 * nenhum dígito. Não diz se vale: veja {@link #telefoneValido}.
	 */
	static @Nullable String normalizarTelefone(@Nullable String telefone) {
		if (telefone == null) {
			return null;
		}
		String digitos = telefone.replaceAll("[^0-9]", "");
		if ((digitos.length() == 12 || digitos.length() == 13) && digitos.startsWith("55")) {
			digitos = digitos.substring(2);
		}
		return digitos.isEmpty() ? null : digitos;
	}

	/** O telefone do responsável na versão, normalizado, quando tem 10 ou 11 dígitos (DDD + número); senão {@code null}. */
	static @Nullable String telefoneValido(@Nullable Map<String, @Nullable String> versao) {
		String digitos = versao == null ? null : normalizarTelefone(versao.get("responsavel_telefone"));
		return digitos != null && (digitos.length() == 10 || digitos.length() == 11) ? digitos : null;
	}

	/**
	 * Só o celular no cliente do Asaas que já existe (DAS3.2), o que o checkout do cartão exige. Roda sob a mesma trava por cliente dos envios da versão e relê o telefone da versão vigente
	 * sob a trava (uma versão salva entre a leitura do checkout e este envio nunca é sobrescrita pelo telefone velho). {@code 422 telefone_obrigatorio} se a vigente não tem telefone válido;
	 * {@code 502 asaas_indisponivel} se o Asaas falhar.
	 */
	void enviarTelefone(long clienteId, String asaasClienteId) {
		var trava = travas.computeIfAbsent(clienteId, id -> new java.util.concurrent.locks.ReentrantLock());
		trava.lock();
		try {
			String telefone = ContextoDoCliente.naCamadaDaEquipe(() -> {
				var vigente = dados.vigente(clienteId);
				return telefoneValido(vigente == null ? null : vigente.dados());
			});
			if (telefone == null) {
				throw new ErroHttp(422, "telefone_obrigatorio");
			}
			try {
				asaas.atualizarCliente(asaasClienteId, Map.of(chaveDoTelefone(telefone), telefone));
			}
			catch (FalhaNoAsaas falha) {
				LOG.warn("O telefone do cliente {} não foi ao Asaas antes do checkout (status {})", clienteId, falha.status());
				throw new ErroHttp(502, "asaas_indisponivel");
			}
		}
		finally {
			trava.unlock();
		}
	}

	/** DAS3.3: 11 dígitos (9 depois do DDD) são celular ({@code mobilePhone}); 10 dígitos são fixo ({@code phone}). */
	static String chaveDoTelefone(String digitos) {
		return digitos.length() == 11 ? "mobilePhone" : "phone";
	}

	private static void colocarTelefone(Map<String, Object> corpo, @Nullable String digitos) {
		if (digitos != null) {
			corpo.put(chaveDoTelefone(digitos), digitos);
		}
	}

	private static void colocar(Map<String, Object> corpo, String chave, @Nullable String valor) {
		if (valor != null && !valor.isBlank()) {
			corpo.put(chave, valor);
		}
	}

	private static String primeiro(@Nullable String... opcoes) {
		for (String o : opcoes) {
			if (o != null && !o.isBlank()) {
				return o;
			}
		}
		return "";
	}

	/** Depois de uma versão nova: se o cliente já está no Asaas, atualiza lá; falha marca a pendência e não propaga. Sem cliente ligado, nada a fazer (a criação já leva a versão). */
	public void atualizarAposVersaoNova(long clienteId) {
		try {
			enviar(clienteId);
		}
		catch (ErroHttp falhou) {
			// já marcada a pendência; a versão gravada fica
		}
	}

	/** A equipe repete a atualização: {@code 409 nao_ligado} sem cliente no Asaas, {@code 502 asaas_indisponivel} se falhar de novo. */
	public void repetir(long clienteId) {
		boolean enviou = enviar(clienteId);
		if (!enviou) {
			throw new ErroHttp(409, "nao_ligado");
		}
	}

	private boolean enviar(long clienteId) {
		var trava = travas.computeIfAbsent(clienteId, id -> new java.util.concurrent.locks.ReentrantLock());
		trava.lock();
		try {
			return enviarSobTrava(clienteId);
		}
		finally {
			trava.unlock();
		}
	}

	private boolean enviarSobTrava(long clienteId) {
		var preparo = ContextoDoCliente.naCamadaDaEquipe(() -> {
			var conta = dados.contaNoAsaas(clienteId);
			if (conta.isEmpty() || conta.get().asaasClienteId() == null) {
				return null;
			}
			var c = conta.get();
			var vigente = dados.vigente(clienteId);
			var corpo = corpoDoCliente(new RepositorioDoAsaas.Conta(c.razaoSocial(), c.documento(), c.emailCobranca(), c.asaasClienteId()),
					vigente == null ? null : vigente.dados());
			return Map.entry(c.asaasClienteId(), corpo);
		});
		if (preparo == null) {
			return false;
		}
		try {
			asaas.atualizarCliente(preparo.getKey(), preparo.getValue());
		}
		catch (FalhaNoAsaas falha) {
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				dados.marcarPendenciaNoAsaas(clienteId, true);
				return null;
			});
			LOG.warn("A atualização do cliente {} no Asaas não passou (status {}); a equipe pode repetir", clienteId, falha.status());
			throw new ErroHttp(502, "asaas_indisponivel");
		}
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			dados.marcarPendenciaNoAsaas(clienteId, false);
			return null;
		});
		return true;
	}
}
