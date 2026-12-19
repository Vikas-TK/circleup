#!/usr/bin/env bash
# CircleUp Dev CA and TLS/mTLS certificate generator (Task C-01).
# Generates a local development Root CA and CA-signed PKCS#8 PEM keys + X.509 certificates
# for Apache APISIX and all 7 CircleUp microservices (HTTPS + gRPC mTLS).

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CA_DIR="${SCRIPT_DIR}/ca"

CA_VALID_DAYS="${CA_VALID_DAYS:-3650}"
LEAF_VALID_DAYS="${LEAF_VALID_DAYS:-365}"
CA_KEY_BITS="${CA_KEY_BITS:-4096}"
LEAF_KEY_BITS="${LEAF_KEY_BITS:-2048}"
CERT_KEY_PERMS="${CERT_KEY_PERMS:-600}"
LAN_IP="${LAN_IP:-}"
EXTRA_DNS="${EXTRA_DNS:-}"

SERVICES=(
  "auth-service"
  "call-service"
  "media-service"
  "events-service"
  "location-service"
  "expense-service"
  "group-service"
)

FORCE=false
RENEW_LEAVES=false
VERIFY_ONLY=false

usage() {
  cat <<'EOF'
Usage: ./generate-certs.sh [OPTIONS]

Generates a development Root CA and CA-signed certificates (PKCS#8 PEM) for
APISIX (HTTPS) and all 7 CircleUp microservices (HTTPS + gRPC mTLS).

Options:
  --force         Regenerate the Root CA and all service/gateway certificates.
  --renew-leaves  Keep the existing Root CA and regenerate all leaf certificates.
  --verify        Verify existing certificates against ca/ca.crt and print details.
  -h, --help      Show this help message.

Optional environment variables:
  LAN_IP           Comma-separated LAN IP(s) to include in APISIX SANs
                   (e.g. LAN_IP=192.168.1.50 for phone browser HTTPS testing).
  EXTRA_DNS        Comma-separated extra DNS name(s) to include in APISIX SANs.
  CA_VALID_DAYS    Root CA validity in days (default: 3650).
  LEAF_VALID_DAYS  Leaf certificate validity in days (default: 365).
  CERT_KEY_PERMS   File mode for service/gateway .key files (default: 600).
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --force)
      FORCE=true
      shift
      ;;
    --renew-leaves)
      RENEW_LEAVES=true
      shift
      ;;
    --verify)
      VERIFY_ONLY=true
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Error: Unknown option '$1'" >&2
      usage >&2
      exit 1
      ;;
  esac
done

if ! command -v openssl >/dev/null 2>&1; then
  echo "Error: 'openssl' was not found in PATH. Install OpenSSL 1.1.1+ or 3.x and retry." >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
cleanup() {
  rm -rf "${TMP_DIR}"
}
trap cleanup EXIT

OPENSSL_BIN="$(command -v openssl)"

to_ossl_path() {
  local p="$1"
  if command -v cygpath >/dev/null 2>&1; then
    case "${OPENSSL_BIN}" in
      /ucrt64/*|/mingw64/*|/mingw32/*|/[a-zA-Z]/*)
        cygpath -m "$p"
        return
        ;;
    esac
  fi
  printf '%s' "$p"
}

trim() {
  local s="$1"
  s="${s#"${s%%[![:space:]]*}"}"
  s="${s%"${s##*[![:space:]]}"}"
  printf '%s' "$s"
}

verify_cert_pair() {
  local name="$1"
  local cert_path="$2"
  local key_path="$3"

  if [[ ! -f "${cert_path}" || ! -f "${key_path}" ]]; then
    echo "Error: Missing certificate or key for ${name} (${cert_path}, ${key_path})" >&2
    return 1
  fi

  local ossl_ca_crt ossl_crt ossl_key
  ossl_ca_crt="$(to_ossl_path "${CA_DIR}/ca.crt")"
  ossl_crt="$(to_ossl_path "${cert_path}")"
  ossl_key="$(to_ossl_path "${key_path}")"

  openssl verify -CAfile "${ossl_ca_crt}" "${ossl_crt}" >/dev/null

  local cert_pub key_pub
  cert_pub="$(openssl x509 -in "${ossl_crt}" -pubkey -noout | openssl sha256)"
  key_pub="$(openssl pkey -in "${ossl_key}" -pubout | openssl sha256)"
  if [[ "${cert_pub}" != "${key_pub}" ]]; then
    echo "Error: Public key mismatch between ${cert_path} and ${key_path}" >&2
    return 1
  fi

  local enddate subject
  enddate="$(openssl x509 -in "${ossl_crt}" -enddate -noout | cut -d= -f2-)"
  subject="$(openssl x509 -in "${ossl_crt}" -subject -noout | cut -d= -f2-)"
  echo "[OK] ${name}: verified against CA | subject=${subject} | expires=${enddate}"
}

verify_all() {
  if [[ ! -f "${CA_DIR}/ca.crt" ]]; then
    echo "Error: CA certificate not found at ${CA_DIR}/ca.crt. Run ./generate-certs.sh first." >&2
    exit 1
  fi

  echo "Verifying Root CA: ${CA_DIR}/ca.crt"
  openssl x509 -in "$(to_ossl_path "${CA_DIR}/ca.crt")" -noout -subject -issuer -dates

  verify_cert_pair "apisix" "${SCRIPT_DIR}/apisix/apisix.crt" "${SCRIPT_DIR}/apisix/apisix.key"
  for svc in "${SERVICES[@]}"; do
    verify_cert_pair "${svc}" "${SCRIPT_DIR}/${svc}/${svc}.crt" "${SCRIPT_DIR}/${svc}/${svc}.key"
  done
  echo "All certificates verified successfully."
}

if [[ "${VERIFY_ONLY}" == true ]]; then
  verify_all
  exit 0
fi

generate_ca() {
  mkdir -p "${CA_DIR}"

  if [[ -f "${CA_DIR}/ca.crt" && -f "${CA_DIR}/ca.key" && "${FORCE}" != true ]]; then
    echo "[SKIP] Root CA already exists at ${CA_DIR}/ca.crt (use --force to regenerate)."
    return 0
  fi

  echo "Generating CircleUp Dev Root CA (${CA_KEY_BITS}-bit RSA PKCS#8)..."
  cat > "${TMP_DIR}/ca.cnf" <<EOF
[ req ]
default_bits       = ${CA_KEY_BITS}
prompt             = no
default_md         = sha256
distinguished_name = dn
x509_extensions    = v3_ca

[ dn ]
C  = IN
O  = CircleUp
OU = Engineering Dev
CN = CircleUp Dev Root CA

[ v3_ca ]
subjectKeyIdentifier   = hash
authorityKeyIdentifier = keyid:always,issuer
basicConstraints       = critical, CA:TRUE, pathlen:0
keyUsage               = critical, keyCertSign, cRLSign
EOF

  local ossl_ca_key ossl_ca_crt ossl_ca_cnf
  ossl_ca_key="$(to_ossl_path "${CA_DIR}/ca.key")"
  ossl_ca_crt="$(to_ossl_path "${CA_DIR}/ca.crt")"
  ossl_ca_cnf="$(to_ossl_path "${TMP_DIR}/ca.cnf")"

  openssl genpkey -algorithm RSA -pkeyopt "rsa_keygen_bits:${CA_KEY_BITS}" -out "${ossl_ca_key}"
  chmod 600 "${CA_DIR}/ca.key"

  openssl req -x509 -new -nodes \
    -key "${ossl_ca_key}" \
    -sha256 \
    -days "${CA_VALID_DAYS}" \
    -config "${ossl_ca_cnf}" \
    -out "${ossl_ca_crt}"
  chmod 644 "${CA_DIR}/ca.crt"

  rm -f "${CA_DIR}/ca.srl"
  echo "[CREATED] Root CA: ${CA_DIR}/ca.crt"
}

generate_leaf() {
  local name="$1"
  local short_alias="$2"
  local is_gateway="$3"

  local out_dir="${SCRIPT_DIR}/${name}"
  local key_path="${out_dir}/${name}.key"
  local crt_path="${out_dir}/${name}.crt"
  local cnf_path="${TMP_DIR}/${name}.cnf"
  local csr_path="${TMP_DIR}/${name}.csr"

  mkdir -p "${out_dir}"

  if [[ -f "${crt_path}" && -f "${key_path}" && "${FORCE}" != true && "${RENEW_LEAVES}" != true ]]; then
    echo "[SKIP] ${name} certificate already exists (use --renew-leaves or --force to regenerate)."
    return 0
  fi

  local dns_entries=("${name}")
  if [[ -n "${short_alias}" && "${short_alias}" != "${name}" ]]; then
    dns_entries+=("${short_alias}")
  fi
  dns_entries+=("localhost" "host.docker.internal")

  local ip_entries=("127.0.0.1" "::1")

  if [[ "${is_gateway}" == true ]]; then
    if [[ -n "${EXTRA_DNS}" ]]; then
      IFS=',' read -r -a extra_dns_arr <<< "${EXTRA_DNS}"
      for d in "${extra_dns_arr[@]}"; do
        d="$(trim "${d}")"
        [[ -n "${d}" ]] && dns_entries+=("${d}")
      done
    fi
    if [[ -n "${LAN_IP}" ]]; then
      IFS=',' read -r -a lan_ip_arr <<< "${LAN_IP}"
      for ip in "${lan_ip_arr[@]}"; do
        ip="$(trim "${ip}")"
        [[ -n "${ip}" ]] && ip_entries+=("${ip}")
      done
    fi
  fi

  cat > "${cnf_path}" <<EOF
[ req ]
default_bits       = ${LEAF_KEY_BITS}
prompt             = no
default_md         = sha256
distinguished_name = dn

[ dn ]
C  = IN
O  = CircleUp
OU = Microservices Dev
CN = ${name}

[ v3_leaf ]
basicConstraints       = critical, CA:FALSE
keyUsage               = critical, digitalSignature, keyEncipherment
extendedKeyUsage       = serverAuth, clientAuth
subjectKeyIdentifier   = hash
authorityKeyIdentifier = keyid,issuer
subjectAltName         = @alt_names

[ alt_names ]
EOF

  local idx=1
  for d in "${dns_entries[@]}"; do
    echo "DNS.${idx} = ${d}" >> "${cnf_path}"
    idx=$((idx + 1))
  done

  idx=1
  for ip in "${ip_entries[@]}"; do
    echo "IP.${idx} = ${ip}" >> "${cnf_path}"
    idx=$((idx + 1))
  done

  local ossl_key ossl_crt ossl_cnf ossl_csr ossl_ca_crt ossl_ca_key ossl_ca_srl
  ossl_key="$(to_ossl_path "${key_path}")"
  ossl_crt="$(to_ossl_path "${crt_path}")"
  ossl_cnf="$(to_ossl_path "${cnf_path}")"
  ossl_csr="$(to_ossl_path "${csr_path}")"
  ossl_ca_crt="$(to_ossl_path "${CA_DIR}/ca.crt")"
  ossl_ca_key="$(to_ossl_path "${CA_DIR}/ca.key")"
  ossl_ca_srl="$(to_ossl_path "${CA_DIR}/ca.srl")"

  openssl genpkey -algorithm RSA -pkeyopt "rsa_keygen_bits:${LEAF_KEY_BITS}" -out "${ossl_key}"
  chmod "${CERT_KEY_PERMS}" "${key_path}"

  openssl req -new \
    -key "${ossl_key}" \
    -config "${ossl_cnf}" \
    -out "${ossl_csr}"

  openssl x509 -req \
    -in "${ossl_csr}" \
    -CA "${ossl_ca_crt}" \
    -CAkey "${ossl_ca_key}" \
    -CAserial "${ossl_ca_srl}" \
    -CAcreateserial \
    -out "${ossl_crt}" \
    -days "${LEAF_VALID_DAYS}" \
    -sha256 \
    -extfile "${ossl_cnf}" \
    -extensions v3_leaf
  chmod 644 "${crt_path}"

  echo "[CREATED] ${name}: ${crt_path}"
}

generate_ca
generate_leaf "apisix" "apisix" true

for svc in "${SERVICES[@]}"; do
  short_name="${svc%-service}"
  generate_leaf "${svc}" "${short_name}" false
done

echo ""
verify_all

