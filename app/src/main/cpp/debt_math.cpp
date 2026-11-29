#include <jni.h>

#include <cstdint>
#include <limits>

namespace {

bool calculate_total(const jlong* amounts, jsize count, jlong* total) {
    if (total == nullptr || (count > 0 && amounts == nullptr)) {
        return false;
    }

    jlong sum = 0;
    for (jsize index = 0; index < count; ++index) {
        const jlong amount = amounts[index];
        if (amount < 0 || sum > std::numeric_limits<jlong>::max() - amount) {
            return false;
        }
        sum += amount;
    }

    *total = sum;
    return true;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_utang_MainActivity_nativeTotalCents(
    JNIEnv* env,
    jobject,
    jlongArray amount_array) {
    if (amount_array == nullptr) {
        return -1;
    }

    const jsize count = env->GetArrayLength(amount_array);
    jlong* amounts = env->GetLongArrayElements(amount_array, nullptr);
    if (amounts == nullptr) {
        return -1;
    }

    jlong total = 0;
    const bool valid = calculate_total(amounts, count, &total);
    env->ReleaseLongArrayElements(amount_array, amounts, JNI_ABORT);
    return valid ? total : -1;
}
